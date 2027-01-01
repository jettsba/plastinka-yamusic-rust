//! Перемотка трека: дорожка под кнопками плеера ([`inline`]) или по верхнему
//! краю его острова ([`edge`]). Толщина, ручка и подпись времени — из [`rail`].
//!
//! Свой виджет, а не `slider` из iced: у того над дорожкой курсор-ладонь, две
//! части дорожки стыкуются у ручки со щелью, а сама она не умеет повторять
//! скругление острова.

use std::time::{Duration, Instant};

use iced::advanced::layout::{self, Layout};
use iced::advanced::renderer::{self, Quad, Renderer as _};
use iced::advanced::widget::{Tree, Widget, tree};
use iced::advanced::{Clipboard, Shell};
use iced::{
    Border, Color, Element, Event, Length, Point, Rectangle, Size, Theme, mouse, touch, window,
};

use super::rail::{self, Look, Touch};
use super::theme;

/// Высота области захвата дорожки под кнопками: линия тонкая, а попасть в неё
/// должно быть легко.
const INLINE_HEIGHT: f32 = 18.0;
/// Дорожка у края: толщина в покое и насколько она толще под курсором.
const EDGE_RAIL: f32 = 4.0;
const EDGE_GROW: f32 = 2.0;
/// Насколько её область захвата выше острова и какой она высоты.
pub const EDGE_ABOVE: f32 = 4.0;
const EDGE_HEIGHT: f32 = 14.0;
/// Зазор от острова до подсказки со временем.
const EDGE_TIP_GAP: f32 = 8.0;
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

/// Остров плеера, по краю которого идёт дорожка.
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
    /// Насколько дорожка под мышью и в руках.
    pub touch: Touch,
    /// Ещё не сыгранная часть.
    pub color: Color,
}

pub struct Timeline<'a, Message> {
    track: Track,
    plate: Option<Plate>,
    clock: fn(f32) -> String,
    on_change: Box<dyn Fn(f32) -> Message + 'a>,
    on_release: Message,
}

/// Дорожка под кнопками плеера. Пока её тянут, над точкой стоит время `clock`.
pub fn inline<'a, Message: Clone + 'a>(
    track: Track,
    clock: fn(f32) -> String,
    on_change: impl Fn(f32) -> Message + 'a,
    on_release: Message,
) -> Element<'a, Message> {
    Element::new(Timeline {
        track,
        plate: None,
        clock,
        on_change: Box::new(on_change),
        on_release,
    })
}

/// Дорожка по верхнему краю острова: повторяет его скругление. Времени рядом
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
    /// Показанная позиция, секунды.
    fn value(&self, state: &State) -> f32 {
        state.shown.unwrap_or(self.track.value)
    }

    fn share(&self, state: &State) -> f32 {
        if self.track.end <= 0.0 {
            return 0.0;
        }
        (self.value(state) / self.track.end).clamp(0.0, 1.0)
    }

    /// Дорожка — верхняя полоска самого острова: рисуем остров целиком и
    /// обрезаем, тогда скругление совпадает точно.
    fn draw_edge(
        &self,
        renderer: &mut iced::Renderer,
        bounds: Rectangle,
        plate: Plate,
        state: &State,
    ) {
        let touch = self.track.touch;
        let engaged = if self.track.enabled {
            touch.hover.max(touch.grab)
        } else {
            0.0
        };
        let shape = Rectangle {
            y: bounds.y + EDGE_ABOVE,
            height: plate.height,
            ..bounds
        };
        let thick = EDGE_RAIL + EDGE_GROW * engaged;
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
        let played = shape.width * self.share(state);
        part(shape.width, self.track.color);
        if self.track.enabled {
            part(played, theme::accent());
        }
        if engaged <= 0.0 {
            return;
        }
        // Ручка не вылезает за углы острова; слоем выше, иначе полоска закрыла
        // бы её.
        let radius = rail::KNOB * engaged;
        let knob = shape.x + radius + (shape.width - 2.0 * radius) * self.share(state);
        renderer.with_layer(bounds.expand(rail::KNOB), |renderer| {
            rail::knob(renderer, Point::new(knob, shape.y + thick / 2.0), radius);
        });
        if let Some(x) = state.at {
            let time = (self.clock)(time_at(x, bounds, self.track.end));
            let tip = format!("{time} / {}", (self.clock)(self.track.end));
            let bottom = shape.y - EDGE_TIP_GAP;
            rail::bubble(renderer, &tip, x, bottom, Some(bounds), engaged);
        }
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
        if let Some(plate) = self.plate {
            self.draw_edge(renderer, bounds, plate, state);
            return;
        }
        let Track {
            touch,
            enabled,
            color,
            ..
        } = self.track;
        let time = (self.clock)(self.value(state));
        Look::seek(self.share(state), touch, enabled, color, time).draw(renderer, bounds);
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
            touch: Touch {
                hover: 0.0,
                grab: 0.0,
            },
            color: Color::BLACK,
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
