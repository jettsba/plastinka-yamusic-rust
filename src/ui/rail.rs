//! Дорожка: тонкая линия, которая показывает, где сейчас музыка. В плеере она
//! толще под мышью, а пока её тянут — ещё толще, и над точкой стоит время.
//! Та же линия, только в 2 px, идёт под играющей строкой в списках и очереди.
//!
//! Виджет только рисует. Нажатия в плеере ловит невидимый ползунок iced,
//! который лежит поверх (`bar` в `library.rs`): у своей ручки iced две части
//! дорожки стыкуются со щелью, заметной на толстой линии.

use iced::advanced::layout::{self, Layout};
use iced::advanced::renderer::{self, Quad, Renderer as _};
use iced::advanced::text::{self, Paragraph as _, Renderer as _};
use iced::advanced::widget::{Tree, Widget};
use iced::widget::text::{LineHeight, Shaping, Wrapping};
use iced::{Border, Color, Element, Length, Pixels, Rectangle, Size, Theme, mouse};

use super::theme::{self, Style};

/// Толщина дорожки плеера: в покое, под мышью и пока её тянут.
const IDLE: f32 = 4.0;
const HOVERED: f32 = 6.0;
const GRABBED: f32 = 12.0;
/// Толщина линии под играющей строкой.
pub const THIN: f32 = 2.0;
/// Радиус ручки под мышью.
const KNOB: f32 = 6.0;
/// Подпись времени: поля, зазор до дорожки и сдвиг при появлении.
const BUBBLE_PAD: f32 = 8.0;
const BUBBLE_HEIGHT: f32 = 24.0;
const BUBBLE_GAP: f32 = 6.0;
const BUBBLE_RISE: f32 = 4.0;

type Paragraph = <iced::Renderer as text::Renderer>::Paragraph;

/// Дорожка плеера.
pub struct Rail {
    /// Сыгранная доля, 0…1.
    share: f32,
    height: f32,
    thickness: f32,
    /// Радиус ручки; 0 — не видна.
    knob: f32,
    /// Ещё не сыгранная часть.
    track: Color,
    /// Сыгранная; `None` — перематывать нечего.
    fill: Option<Color>,
    /// Время над точкой и насколько оно проступило.
    bubble: Option<(String, f32)>,
}

/// Состояние дорожки плеера: доли наведения и перетаскивания (0…1).
#[derive(Debug, Clone, Copy, PartialEq)]
pub struct Touch {
    pub hover: f32,
    pub grab: f32,
}

impl Touch {
    fn thickness(self) -> f32 {
        let idle = IDLE + (HOVERED - IDLE) * self.hover;
        idle + (GRABBED - idle) * self.grab
    }

    /// Ручка видна под мышью и прячется, пока дорожку тянут: точку тогда
    /// показывает край заливки и время над ним.
    fn knob(self) -> f32 {
        KNOB * self.hover * (1.0 - self.grab)
    }
}

/// Дорожка плеера высотой `height`. `time` — подпись точки, пока её тянут.
pub fn seek(
    share: f32,
    height: f32,
    touch: Touch,
    enabled: bool,
    track: Color,
    time: String,
) -> Rail {
    Rail {
        share: clean(share),
        height,
        thickness: touch.thickness(),
        knob: if enabled { touch.knob() } else { 0.0 },
        track,
        fill: enabled.then(theme::accent),
        bubble: (enabled && touch.grab > 0.0).then_some((time, touch.grab)),
    }
}

/// Линия под играющей строкой.
pub fn thin(share: f32) -> Rail {
    Rail {
        share: clean(share),
        height: THIN,
        thickness: THIN,
        knob: 0.0,
        track: theme::tint(0.14),
        fill: Some(theme::accent()),
        bubble: None,
    }
}

/// Сыгранная доля: длительность приходит от сервера и бывает нулевой.
fn clean(share: f32) -> f32 {
    if share.is_finite() {
        share.clamp(0.0, 1.0)
    } else {
        0.0
    }
}

/// Время над точкой, подпись — цветами наоборот, как у подсказок.
fn caption(content: &str, bounds: Size) -> text::Text<&str, iced::Font> {
    let (size, line, font) = Style::CaptionStrong.metrics();
    text::Text {
        content,
        bounds,
        size: Pixels(size),
        line_height: LineHeight::Absolute(Pixels(line)),
        font,
        align_x: text::Alignment::Center,
        align_y: iced::alignment::Vertical::Center,
        shaping: Shaping::Basic,
        wrapping: Wrapping::None,
    }
}

fn pill(renderer: &mut iced::Renderer, bounds: Rectangle, color: Color) {
    if bounds.width <= 0.0 || bounds.height <= 0.0 {
        return;
    }
    renderer.fill_quad(
        Quad {
            bounds,
            border: Border::default().rounded(bounds.height / 2.0),
            ..Quad::default()
        },
        color,
    );
}

impl<Message> Widget<Message, Theme, iced::Renderer> for Rail {
    fn size(&self) -> Size<Length> {
        Size::new(Length::Fill, Length::Fixed(self.height))
    }

    fn layout(
        &mut self,
        _tree: &mut Tree,
        _renderer: &iced::Renderer,
        limits: &layout::Limits,
    ) -> layout::Node {
        layout::atomic(limits, Length::Fill, self.height)
    }

    fn draw(
        &self,
        _tree: &Tree,
        renderer: &mut iced::Renderer,
        _theme: &Theme,
        _style: &renderer::Style,
        layout: Layout<'_>,
        _cursor: mouse::Cursor,
        _viewport: &Rectangle,
    ) {
        let bounds = layout.bounds();
        let middle = bounds.center_y();
        let point = bounds.x + bounds.width * self.share;
        let rail = Rectangle {
            y: middle - self.thickness / 2.0,
            height: self.thickness,
            ..bounds
        };
        pill(renderer, rail, self.track);
        if let Some(fill) = self.fill {
            pill(
                renderer,
                Rectangle {
                    width: bounds.width * self.share,
                    ..rail
                },
                fill,
            );
        }
        if self.knob > 0.0 {
            pill(
                renderer,
                Rectangle {
                    x: point - self.knob,
                    y: middle - self.knob,
                    width: self.knob * 2.0,
                    height: self.knob * 2.0,
                },
                theme::text_primary(),
            );
        }
        if let Some((time, shown)) = &self.bubble {
            let wide = Paragraph::with_text(caption(time, Size::new(f32::INFINITY, 16.0)));
            let size = Size::new(wide.min_width() + 2.0 * BUBBLE_PAD, BUBBLE_HEIGHT);
            let bubble = Rectangle::new(
                iced::Point::new(
                    point - size.width / 2.0,
                    bounds.y - BUBBLE_GAP - size.height + BUBBLE_RISE * (1.0 - shown),
                ),
                size,
            );
            // Своим слоем: в одном слое iced рисует значки и текст поверх
            // любых прямоугольников, и кнопки просвечивали бы сквозь подпись.
            renderer.with_layer(bubble, |renderer| {
                renderer.fill_quad(
                    Quad {
                        bounds: bubble,
                        border: Border::default().rounded(7),
                        ..Quad::default()
                    },
                    theme::alpha(theme::text_primary(), *shown),
                );
                renderer.fill_text(
                    caption(time, size).with_content(time.clone()),
                    bubble.center(),
                    theme::alpha(theme::surface_1(), *shown),
                    bubble,
                );
            });
        }
    }
}

impl<'a, Message: 'a> From<Rail> for Element<'a, Message> {
    fn from(rail: Rail) -> Self {
        Element::new(rail)
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn rail_grows_under_the_mouse_and_while_dragged() {
        let touch = |hover, grab| Touch { hover, grab };
        assert_eq!(touch(0.0, 0.0).thickness(), IDLE);
        assert_eq!(touch(1.0, 0.0).thickness(), HOVERED);
        // Мышь могла уйти с дорожки, пока её тянут: толщина та же.
        assert_eq!(touch(1.0, 1.0).thickness(), GRABBED);
        assert_eq!(touch(0.0, 1.0).thickness(), GRABBED);
    }

    #[test]
    fn knob_hides_while_dragged() {
        let touch = |hover, grab| Touch { hover, grab };
        assert_eq!(touch(0.0, 0.0).knob(), 0.0);
        assert_eq!(touch(1.0, 0.0).knob(), KNOB);
        assert_eq!(touch(1.0, 1.0).knob(), 0.0);
    }

    #[test]
    fn share_survives_broken_duration() {
        assert_eq!(clean(f32::NAN), 0.0);
        assert_eq!(clean(1.0 / 0.0), 0.0);
        assert_eq!(clean(-0.5), 0.0);
        assert_eq!(clean(1.5), 1.0);
        assert_eq!(clean(0.25), 0.25);
    }
}
