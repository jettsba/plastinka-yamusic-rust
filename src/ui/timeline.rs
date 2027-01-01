//! Перемотка трека: дорожка под кнопками плеера ([`inline`]) или по верхнему
//! краю его подложки ([`edge`]).
//!
//! Свой виджет, а не `slider` из iced: у того над дорожкой курсор-ладонь, а
//! дорожка не умеет повторять скругление подложки.

use std::time::{Duration, Instant};

use iced::advanced::layout::{self, Layout};
use iced::advanced::renderer::{self, Quad, Renderer as _};
use iced::advanced::text::{self, Renderer as _};
use iced::advanced::widget::{Tree, Widget, tree};
use iced::advanced::{Clipboard, Shell};
use iced::{
    Border, Color, Element, Event, Length, Pixels, Point, Rectangle, Size, Theme, alignment, mouse,
    touch, window,
};

use super::theme::{self, Style};

/// Высота области захвата дорожки под кнопками.
const INLINE_HEIGHT: f32 = 16.0;
/// Толщина дорожки; у верхнего края под курсором она толще.
const RAIL: f32 = 4.0;
const EDGE_GROW: f32 = 2.0;
/// Радиус ручки.
const KNOB: f32 = 6.0;
/// Дорожка у края: насколько область захвата выше подложки и её высота.
pub const EDGE_ABOVE: f32 = 4.0;
pub const EDGE_HEIGHT: f32 = 14.0;
/// Подсказка со временем: высота, поля, зазор до дорожки и ширина символа
/// (с запасом, текст стоит по центру).
const TIP_HEIGHT: f32 = 26.0;
const TIP_SIDE: f32 = 10.0;
const TIP_GAP: f32 = 8.0;
const TIP_CHAR: f32 = 6.6;
/// Точность перемотки, секунды.
const STEP: f32 = 0.01;
/// Плеер сообщает позицию раз в секунду, между событиями дорожка ведёт её
/// сама, но не дольше этого: звук мог встать.
const AHEAD: f32 = 1.5;
/// Сдвиг полоски, ради которого стоит рисовать кадр.
const MOVE: f32 = 0.5;
/// Кадры хода не чаще и не реже этого, секунды.
const WAKE_MIN: f32 = 1.0 / 60.0;
const WAKE_MAX: f32 = 1.0;
/// Позиция из события округлена и чуть отстаёт от показанной: на столько
/// секунд полоска ждёт на месте, а не отскакивает назад.
const HOLD: f32 = 0.5;

/// Подложка плеера, по краю которой идёт дорожка.
#[derive(Debug, Clone, Copy)]
pub struct Plate {
    pub height: f32,
    pub radius: f32,
}

/// Что показывает дорожка.
#[derive(Debug, Clone, Copy)]
pub struct Track {
    /// Длительность, секунды (больше нуля).
    pub end: f32,
    pub value: f32,
    /// С какого момента звук идёт от `value`. `None` — позиция стоит.
    pub since: Option<Instant>,
    pub enabled: bool,
    /// Доля наведения: ручка и цвет акцента проявляются плавно.
    pub hover: f32,
}

pub struct Timeline<'a, Message> {
    track: Track,
    plate: Option<Plate>,
    clock: fn(f32) -> String,
    on_change: Box<dyn Fn(f32) -> Message + 'a>,
    on_release: Message,
}

/// Дорожка под кнопками плеера.
pub fn inline<'a, Message: Clone + 'a>(
    track: Track,
    on_change: impl Fn(f32) -> Message + 'a,
    on_release: Message,
) -> Element<'a, Message> {
    Element::new(Timeline {
        track,
        plate: None,
        clock: |_| String::new(),
        on_change: Box::new(on_change),
        on_release,
    })
}

/// Дорожка по верхнему краю подложки: повторяет её скругление. Времени рядом
/// нет, поэтому под курсором всплывает подсказка «время / длительность».
pub fn edge<'a, Message: Clone + 'a>(
    track: Track,
    plate: Plate,
    clock: fn(f32) -> String,
    on_change: impl Fn(f32) -> Message + 'a,
    on_release: Message,
) -> Element<'a, Message> {
    Element::new(Timeline {
        track,
        plate: Some(plate),
        clock,
        on_change: Box::new(on_change),
        on_release,
    })
}

#[derive(Debug, Default)]
struct State {
    dragging: bool,
    /// Где курсор был над дорожкой: подсказка тает на том же месте.
    at: Option<f32>,
    /// Показанная позиция, секунды.
    shown: Option<f32>,
}

/// Позиция в момент `now`.
fn value_at(track: &Track, now: Instant) -> f32 {
    let ahead = track.since.map_or(0.0, |since| {
        now.saturating_duration_since(since)
            .as_secs_f32()
            .min(AHEAD)
    });
    (track.value + ahead).min(track.end)
}

/// Что показать после `shown`, когда позиция стала `value`.
fn settle(shown: Option<f32>, value: f32) -> f32 {
    shown
        .filter(|shown| (0.0..HOLD).contains(&(shown - value)))
        .unwrap_or(value)
}

/// Через сколько полоска шириной `width` заметно сдвинется.
fn next_move(width: f32, end: f32) -> Duration {
    let wait = if width > 0.0 {
        MOVE * end / width
    } else {
        WAKE_MAX
    };
    Duration::from_secs_f32(wait.clamp(WAKE_MIN, WAKE_MAX))
}

/// Время под точкой `x` дорожки `bounds`.
fn time_at(x: f32, bounds: Rectangle, end: f32) -> f32 {
    if bounds.width <= 0.0 {
        return 0.0;
    }
    let share = ((x - bounds.x) / bounds.width).clamp(0.0, 1.0);
    ((share * end / STEP).round() * STEP).min(end)
}

impl<Message> Timeline<'_, Message> {
    fn share(&self, state: &State) -> f32 {
        if self.track.end <= 0.0 {
            return 0.0;
        }
        let value = state.shown.unwrap_or(self.track.value);
        (value / self.track.end).clamp(0.0, 1.0)
    }

    /// Насколько дорожка «в руках»: 1 — тянут, иначе доля наведения.
    fn engaged(&self, state: &State) -> f32 {
        match (self.track.enabled, state.dragging) {
            (false, _) => 0.0,
            (true, true) => 1.0,
            (true, false) => self.track.hover,
        }
    }

    fn draw_knob(renderer: &mut iced::Renderer, center: Point, radius: f32) {
        if radius <= 0.0 {
            return;
        }
        renderer.fill_quad(
            Quad {
                bounds: Rectangle {
                    x: center.x - radius,
                    y: center.y - radius,
                    width: 2.0 * radius,
                    height: 2.0 * radius,
                },
                border: Border::default().rounded(radius),
                ..Quad::default()
            },
            theme::text_primary(),
        );
    }

    fn draw_inline(
        renderer: &mut iced::Renderer,
        bounds: Rectangle,
        filled: Color,
        engaged: f32,
        share: f32,
    ) {
        let radius = KNOB * engaged;
        let knob = bounds.x + radius + (bounds.width - 2.0 * radius) * share;
        let rail = Rectangle {
            y: bounds.center_y() - RAIL / 2.0,
            height: RAIL,
            ..bounds
        };
        let mut part = |bounds: Rectangle, color: Color| {
            if bounds.width > 0.0 {
                renderer.fill_quad(
                    Quad {
                        bounds,
                        border: Border::default().rounded(RAIL / 2.0),
                        ..Quad::default()
                    },
                    color,
                );
            }
        };
        part(rail, theme::surface_4());
        part(
            Rectangle {
                width: knob - rail.x,
                ..rail
            },
            filled,
        );
        Self::draw_knob(renderer, Point::new(knob, bounds.center_y()), radius);
    }

    fn draw_edge(
        renderer: &mut iced::Renderer,
        bounds: Rectangle,
        plate: Plate,
        filled: Color,
        engaged: f32,
        share: f32,
    ) {
        let shape = Rectangle {
            y: bounds.y + EDGE_ABOVE,
            height: plate.height,
            ..bounds
        };
        let thick = RAIL + EDGE_GROW * engaged;
        // Дорожка — верхняя полоска самой подложки: рисуем подложку целиком и
        // обрезаем, тогда скругление совпадает точно.
        let mut part = |width: f32, color: Color| {
            let clip = Rectangle {
                width,
                height: thick,
                ..shape
            };
            if width > 0.0 {
                renderer.with_layer(clip, |renderer| {
                    renderer.fill_quad(
                        Quad {
                            bounds: shape,
                            border: Border::default().rounded(plate.radius),
                            ..Quad::default()
                        },
                        color,
                    );
                });
            }
        };
        part(shape.width, theme::surface_4());
        part(shape.width * share, filled);
        let radius = KNOB * engaged;
        let knob = shape.x + radius + (shape.width - 2.0 * radius) * share;
        // Ручка — слоем выше полоски.
        renderer.with_layer(bounds.expand(KNOB), |renderer| {
            Self::draw_knob(renderer, Point::new(knob, shape.y + thick / 2.0), radius);
        });
    }

    /// Подсказка «время / длительность» над точкой `x`.
    fn draw_tip(
        &self,
        renderer: &mut iced::Renderer,
        bounds: Rectangle,
        x: f32,
        time: f32,
        shown: f32,
    ) {
        let content = format!("{} / {}", (self.clock)(time), (self.clock)(self.track.end));
        let chars = u16::try_from(content.chars().count()).unwrap_or(u16::MAX);
        let width = f32::from(chars) * TIP_CHAR + 2.0 * TIP_SIDE;
        let most = (bounds.x + bounds.width - width).max(bounds.x);
        let card = Rectangle {
            x: (x - width / 2.0).clamp(bounds.x, most),
            y: bounds.y + EDGE_ABOVE - TIP_GAP - TIP_HEIGHT,
            width,
            height: TIP_HEIGHT,
        };
        let (size, line, font) = Style::Caption.metrics();
        renderer.with_layer(card, |renderer| {
            renderer.fill_quad(
                Quad {
                    bounds: card,
                    border: Border {
                        color: theme::alpha(theme::outline(), shown),
                        width: 1.0,
                        radius: (TIP_HEIGHT / 2.0).into(),
                    },
                    ..Quad::default()
                },
                theme::alpha(theme::surface_3(), shown),
            );
            renderer.fill_text(
                text::Text {
                    content,
                    bounds: card.size(),
                    size: Pixels(size),
                    line_height: text::LineHeight::Absolute(Pixels(line)),
                    font,
                    align_x: text::Alignment::Center,
                    align_y: alignment::Vertical::Center,
                    shaping: text::Shaping::Basic,
                    wrapping: text::Wrapping::None,
                },
                card.center(),
                theme::alpha(theme::text_primary(), shown),
                card,
            );
        });
    }
}

impl<Message: Clone> Widget<Message, Theme, iced::Renderer> for Timeline<'_, Message> {
    fn tag(&self) -> tree::Tag {
        tree::Tag::of::<State>()
    }

    fn state(&self) -> tree::State {
        tree::State::new(State::default())
    }

    fn size(&self) -> Size<Length> {
        Size::new(Length::Fill, Length::Shrink)
    }

    fn layout(
        &mut self,
        _tree: &mut Tree,
        _renderer: &iced::Renderer,
        limits: &layout::Limits,
    ) -> layout::Node {
        let height = if self.plate.is_some() {
            EDGE_HEIGHT
        } else {
            INLINE_HEIGHT
        };
        layout::atomic(limits, Length::Fill, height)
    }

    fn update(
        &mut self,
        tree: &mut Tree,
        event: &Event,
        layout: Layout<'_>,
        cursor: mouse::Cursor,
        _renderer: &iced::Renderer,
        _clipboard: &mut dyn Clipboard,
        shell: &mut Shell<'_, Message>,
        _viewport: &Rectangle,
    ) {
        let state = tree.state.downcast_mut::<State>();
        let bounds = layout.bounds();
        match event {
            Event::Window(window::Event::RedrawRequested(now)) => {
                let value = value_at(&self.track, *now);
                state.shown = Some(if self.track.since.is_some() {
                    settle(state.shown, value)
                } else {
                    value
                });
                if self.track.since.is_some()
                    && value < self.track.end
                    && let Some(at) = now.checked_add(next_move(bounds.width, self.track.end))
                {
                    shell.request_redraw_at(window::RedrawRequest::At(at));
                }
            }
            Event::Mouse(mouse::Event::ButtonPressed(mouse::Button::Left))
            | Event::Touch(touch::Event::FingerPressed { .. }) => {
                if let Some(at) = cursor.position_over(bounds)
                    && self.track.enabled
                {
                    state.dragging = true;
                    state.at = Some(at.x);
                    shell.publish((self.on_change)(time_at(at.x, bounds, self.track.end)));
                    shell.capture_event();
                }
            }
            Event::Mouse(mouse::Event::ButtonReleased(mouse::Button::Left))
            | Event::Touch(touch::Event::FingerLifted { .. } | touch::Event::FingerLost { .. }) => {
                if state.dragging {
                    state.dragging = false;
                    shell.publish(self.on_release.clone());
                    shell.capture_event();
                }
            }
            Event::Mouse(mouse::Event::CursorMoved { .. })
            | Event::Touch(touch::Event::FingerMoved { .. }) => {
                // Тянут и за пределами дорожки: курсор берём без учёта слоёв.
                if state.dragging {
                    if let Some(at) = cursor.land().position() {
                        state.at = Some(at.x);
                        shell.publish((self.on_change)(time_at(at.x, bounds, self.track.end)));
                        shell.capture_event();
                    }
                } else if let Some(at) = cursor.position_over(bounds) {
                    state.at = Some(at.x);
                    if self.plate.is_some() {
                        shell.request_redraw();
                    }
                }
            }
            _ => {}
        }
    }

    fn draw(
        &self,
        tree: &Tree,
        renderer: &mut iced::Renderer,
        _theme: &Theme,
        _style: &renderer::Style,
        layout: Layout<'_>,
        _cursor: mouse::Cursor,
        _viewport: &Rectangle,
    ) {
        let state = tree.state.downcast_ref::<State>();
        let bounds = layout.bounds();
        let engaged = self.engaged(state);
        let share = self.share(state);
        let filled = if self.track.enabled {
            theme::mix(theme::text_secondary(), theme::accent(), engaged)
        } else {
            theme::surface_4()
        };
        let Some(plate) = self.plate else {
            Self::draw_inline(renderer, bounds, filled, engaged, share);
            return;
        };
        Self::draw_edge(renderer, bounds, plate, filled, engaged, share);
        if let Some(x) = state.at
            && engaged > 0.0
        {
            let time = time_at(x, bounds, self.track.end);
            self.draw_tip(renderer, bounds, x, time, engaged);
        }
    }

    fn mouse_interaction(
        &self,
        tree: &Tree,
        layout: Layout<'_>,
        cursor: mouse::Cursor,
        _viewport: &Rectangle,
        _renderer: &iced::Renderer,
    ) -> mouse::Interaction {
        let dragging = tree.state.downcast_ref::<State>().dragging;
        if self.track.enabled && (dragging || cursor.is_over(layout.bounds())) {
            mouse::Interaction::Pointer
        } else {
            mouse::Interaction::None
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn rail_moves_between_player_events() {
        let start = Instant::now();
        let after = |millis| start + Duration::from_millis(millis);
        let mut track = Track {
            end: 200.0,
            value: 10.0,
            since: Some(start),
            enabled: true,
            hover: 0.0,
        };
        assert!((value_at(&track, after(500)) - 10.5).abs() < 0.001);
        // События пропали: полоска не убегает от звука.
        assert!((value_at(&track, after(9_000)) - 11.5).abs() < 0.001);
        track.value = 199.8;
        assert_eq!(value_at(&track, after(900)), 200.0);
        // Пауза.
        track.since = None;
        assert_eq!(value_at(&track, after(900)), 199.8);
    }

    #[test]
    fn rail_waits_for_late_position_but_follows_seeks() {
        assert_eq!(settle(None, 5.0), 5.0);
        assert_eq!(settle(Some(11.05), 11.0), 11.05);
        assert_eq!(settle(Some(11.0), 11.2), 11.2);
        assert_eq!(settle(Some(60.0), 5.0), 5.0);
    }

    #[test]
    fn frames_follow_the_speed_of_the_rail() {
        let wait = next_move(1000.0, 200.0).as_secs_f32();
        assert!((wait - 0.1).abs() < 0.001);
        // Короткий звук и час подкаста — в пределах.
        assert_eq!(next_move(1000.0, 1.0), Duration::from_secs_f32(WAKE_MIN));
        assert_eq!(next_move(400.0, 3600.0), Duration::from_secs(1));
        assert_eq!(next_move(0.0, 200.0), Duration::from_secs(1));
    }

    #[test]
    fn cursor_maps_to_time_within_the_track() {
        let bounds = Rectangle {
            x: 100.0,
            y: 0.0,
            width: 200.0,
            height: EDGE_HEIGHT,
        };
        assert_eq!(time_at(100.0, bounds, 240.0), 0.0);
        assert!((time_at(200.0, bounds, 240.0) - 120.0).abs() < 0.01);
        // За краями дорожки — начало и конец, а не за ними.
        assert_eq!(time_at(-50.0, bounds, 240.0), 0.0);
        assert_eq!(time_at(900.0, bounds, 240.0), 240.0);
        // Дорожка без ширины (окно ещё не разложено) не даёт NaN.
        let empty = Rectangle {
            width: 0.0,
            ..bounds
        };
        assert_eq!(time_at(100.0, empty, 240.0), 0.0);
    }
}
