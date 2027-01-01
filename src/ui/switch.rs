//! Переключатель настроек: ручка плавно переезжает, цвет меняется вместе с ней.
//!
//! У `toggler` из iced положения два, и между ними он перескакивает за кадр.
//! Анимация живёт в дереве виджетов, кадры виджет просит сам и только пока
//! ручка едет (как [`super::anim::hover_fill`]).

use iced::advanced::layout::{self, Layout};
use iced::advanced::renderer::{self, Quad, Renderer as _};
use iced::advanced::widget::{Tree, Widget, tree};
use iced::advanced::{Clipboard, Shell};
use iced::animation::{Animation, Easing};
use iced::time::Instant;
use iced::{Border, Element, Event, Length, Rectangle, Size, Theme, mouse, touch, window};

use super::{anim, theme};

const WIDTH: f32 = 44.0;
const HEIGHT: f32 = 22.0;
/// Зазор между ручкой и краем.
const GAP: f32 = 3.0;
/// Непрозрачность неактивного переключателя.
const DISABLED: f32 = 0.4;

pub struct Switch<'a, Message> {
    on: bool,
    /// Без него переключатель неактивен.
    on_toggle: Option<Box<dyn Fn(bool) -> Message + 'a>>,
}

pub fn switch<'a, Message: 'a>(
    on: bool,
    on_toggle: Option<Box<dyn Fn(bool) -> Message + 'a>>,
) -> Element<'a, Message> {
    Element::new(Switch { on, on_toggle })
}

struct State {
    on: bool,
    hovered: bool,
    /// По этому переключателю нажали: ждём новое значение.
    pressed: bool,
    slide: Animation<bool>,
}

fn slide(on: bool) -> Animation<bool> {
    Animation::new(on)
        .duration(anim::PANEL)
        .easing(Easing::EaseInOutCubic)
}

impl State {
    /// Новое значение. Едет только после своего нажатия: при смене раздела
    /// iced отдаёт это же состояние другому переключателю, и без проверки он
    /// «переключался» бы сам при открытии страницы.
    fn sync(&mut self, on: bool, now: Instant) {
        if self.on == on {
            return;
        }
        self.on = on;
        if std::mem::take(&mut self.pressed) {
            self.slide.go_mut(on, now);
        } else {
            self.slide = slide(on);
        }
    }
}

impl<Message> Widget<Message, Theme, iced::Renderer> for Switch<'_, Message> {
    fn tag(&self) -> tree::Tag {
        tree::Tag::of::<State>()
    }

    fn state(&self) -> tree::State {
        tree::State::new(State {
            on: self.on,
            hovered: false,
            pressed: false,
            slide: slide(self.on),
        })
    }

    fn diff(&self, tree: &mut Tree) {
        tree.state
            .downcast_mut::<State>()
            .sync(self.on, Instant::now());
    }

    fn size(&self) -> Size<Length> {
        Size::new(Length::Fixed(WIDTH), Length::Fixed(HEIGHT))
    }

    fn layout(
        &mut self,
        _tree: &mut Tree,
        _renderer: &iced::Renderer,
        limits: &layout::Limits,
    ) -> layout::Node {
        layout::atomic(limits, WIDTH, HEIGHT)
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
        let over = cursor.is_over(layout.bounds());
        match event {
            Event::Mouse(mouse::Event::ButtonPressed(mouse::Button::Left))
            | Event::Touch(touch::Event::FingerPressed { .. }) => {
                if let Some(on_toggle) = self.on_toggle.as_ref().filter(|_| over) {
                    state.pressed = true;
                    shell.publish(on_toggle(!self.on));
                    shell.capture_event();
                }
            }
            Event::Window(window::Event::RedrawRequested(now)) => {
                if state.slide.is_animating(*now) {
                    shell.request_redraw();
                }
            }
            Event::Mouse(_) if over != state.hovered => {
                state.hovered = over;
                shell.request_redraw();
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
        let t = anim::progress(&state.slide, Instant::now()).clamp(0.0, 1.0);
        let enabled = self.on_toggle.is_some();
        let (off, on) = if enabled && state.hovered {
            (theme::outline(), theme::accent_hover())
        } else {
            (theme::surface_4(), theme::accent())
        };
        let shade = |color| {
            if enabled {
                color
            } else {
                theme::alpha(color, DISABLED)
            }
        };
        renderer.fill_quad(
            Quad {
                bounds,
                border: Border::default().rounded(bounds.height / 2.0),
                ..Quad::default()
            },
            shade(theme::mix(off, on, t)),
        );
        let side = bounds.height - 2.0 * GAP;
        renderer.fill_quad(
            Quad {
                bounds: Rectangle {
                    x: bounds.x + GAP + (bounds.width - bounds.height) * t,
                    y: bounds.y + GAP,
                    width: side,
                    height: side,
                },
                border: Border::default().rounded(side / 2.0),
                ..Quad::default()
            },
            shade(theme::mix(theme::text_secondary(), theme::on_accent(), t)),
        );
    }

    fn mouse_interaction(
        &self,
        _tree: &Tree,
        layout: Layout<'_>,
        cursor: mouse::Cursor,
        _viewport: &Rectangle,
        _renderer: &iced::Renderer,
    ) -> mouse::Interaction {
        if self.on_toggle.is_some() && cursor.is_over(layout.bounds()) {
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
    fn slides_only_after_its_own_press() {
        let now = Instant::now();
        let mut state = State {
            on: false,
            hovered: false,
            pressed: false,
            slide: slide(false),
        };
        // Другая страница с другим значением: сразу на месте.
        state.sync(true, now);
        assert!(!state.slide.is_animating(now));
        assert_eq!(anim::progress(&state.slide, now), 1.0);
        // Своё нажатие: едет и доезжает.
        state.pressed = true;
        state.sync(false, now);
        assert!(state.slide.is_animating(now));
        assert!(!state.pressed);
        let later = now + anim::PANEL * 2;
        assert_eq!(anim::progress(&state.slide, later), 0.0);
    }
}
