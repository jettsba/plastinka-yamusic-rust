//! Переключатель «вкл/выкл»: дорожка и ручка, которая переезжает той же
//! пружиной, что подсветка меню. Ход держит сам виджет, кадры он просит только
//! на время переезда.

use iced::advanced::layout::{self, Layout};
use iced::advanced::renderer::{self, Quad, Renderer as _};
use iced::advanced::widget::{Tree, Widget, tree};
use iced::advanced::{Clipboard, Shell};
use iced::time::Instant;
use iced::{Border, Color, Element, Event, Length, Rectangle, Size, Theme, mouse, touch, window};

use crate::ui::Message as App;
use crate::ui::anim;
use crate::ui::theme;

const WIDTH: f32 = 44.0;
const HEIGHT: f32 = 26.0;
const KNOB: f32 = 20.0;
/// Зазор между ручкой и краем дорожки.
const PAD: f32 = (HEIGHT - KNOB) / 2.0;

/// Переключатель в положении `on`. Без `on_toggle` он приглушён и не отвечает.
pub fn toggle<'a>(on: bool, on_toggle: Option<Box<dyn Fn(bool) -> App + 'a>>) -> Element<'a, App> {
    Element::new(Toggle { on, on_toggle })
}

struct Toggle<'a> {
    on: bool,
    on_toggle: Option<Box<dyn Fn(bool) -> App + 'a>>,
}

struct State {
    on: bool,
    /// По этому переключателю нажали: ждём новое положение.
    pressed: bool,
    /// Когда ручка тронулась с места.
    moved: Option<Instant>,
    hovered: bool,
}

impl State {
    /// Новое положение. Ручка едет только после своего нажатия: при смене
    /// раздела iced отдаёт это же состояние другому переключателю, и без
    /// проверки он «переключался» бы сам при открытии страницы.
    fn sync(&mut self, on: bool, now: Instant) {
        if self.on != on {
            self.on = on;
            self.moved = std::mem::take(&mut self.pressed).then_some(now);
        }
    }
}

/// Левый край ручки на доле пути `share`: пружина перелетает за единицу, но из
/// дорожки ручка не выходит.
fn knob_left(share: f32) -> f32 {
    let travel = WIDTH - KNOB - 2.0 * PAD;
    (PAD + travel * share).clamp(PAD / 2.0, WIDTH - KNOB - PAD / 2.0)
}

impl Widget<App, Theme, iced::Renderer> for Toggle<'_> {
    fn tag(&self) -> tree::Tag {
        tree::Tag::of::<State>()
    }

    fn state(&self) -> tree::State {
        tree::State::new(State {
            on: self.on,
            pressed: false,
            moved: None,
            hovered: false,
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
        shell: &mut Shell<'_, App>,
        _viewport: &Rectangle,
    ) {
        let state = tree.state.downcast_mut::<State>();
        match event {
            Event::Mouse(mouse::Event::ButtonPressed(mouse::Button::Left))
            | Event::Touch(touch::Event::FingerPressed { .. }) => {
                if let Some(on_toggle) = &self.on_toggle
                    && cursor.is_over(layout.bounds())
                {
                    state.pressed = true;
                    shell.publish(on_toggle(!self.on));
                    shell.capture_event();
                }
            }
            Event::Window(window::Event::RedrawRequested(now)) => match state.moved {
                Some(moved) if now.saturating_duration_since(moved) < anim::NAV_GLIDE => {
                    shell.request_redraw();
                }
                _ => state.moved = None,
            },
            _ => {}
        }
        let hovered = self.on_toggle.is_some() && cursor.is_over(layout.bounds());
        if hovered != state.hovered {
            state.hovered = hovered;
            shell.request_redraw();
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
        let way = state.moved.map_or(1.0, |moved| {
            anim::nav_spring(Instant::now().saturating_duration_since(moved))
        });
        let share = if self.on { way } else { 1.0 - way };
        let (off, on, knob_off, knob_on) = if self.on_toggle.is_none() {
            let knob = theme::text_disabled();
            (theme::surface_3(), theme::surface_3(), knob, knob)
        } else if state.hovered {
            (
                theme::outline(),
                theme::accent_hover(),
                Color::WHITE,
                theme::on_accent(),
            )
        } else {
            (
                theme::surface_4(),
                theme::accent_fill(),
                Color::WHITE,
                theme::on_accent(),
            )
        };
        renderer.fill_quad(
            Quad {
                bounds,
                border: Border::default().rounded(HEIGHT / 2.0),
                ..Quad::default()
            },
            theme::mix(off, on, share),
        );
        renderer.fill_quad(
            Quad {
                bounds: Rectangle {
                    x: bounds.x + knob_left(share),
                    y: bounds.y + PAD,
                    width: KNOB,
                    height: KNOB,
                },
                border: Border::default().rounded(KNOB / 2.0),
                ..Quad::default()
            },
            theme::mix(knob_off, knob_on, share),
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
        match (cursor.is_over(layout.bounds()), &self.on_toggle) {
            (true, Some(_)) => mouse::Interaction::Pointer,
            (true, None) => mouse::Interaction::NotAllowed,
            (false, _) => mouse::Interaction::default(),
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
            pressed: false,
            moved: None,
            hovered: false,
        };
        // Другая страница с другим значением: сразу на месте.
        state.sync(true, now);
        assert!(state.on && state.moved.is_none());
        // Своё нажатие: едет.
        state.pressed = true;
        state.sync(false, now);
        assert!(!state.on && !state.pressed);
        assert_eq!(state.moved, Some(now));
    }

    #[test]
    fn knob_rests_at_the_edges_and_stays_on_the_track() {
        assert_eq!(knob_left(0.0), 3.0);
        assert_eq!(knob_left(1.0), 21.0);
        // Пружина перелетает, ручка остаётся на дорожке.
        for share in [-0.2, 1.015, 1.5] {
            let left = knob_left(share);
            assert!(left > 0.0 && left + KNOB < WIDTH, "{share}: {left}");
        }
    }
}
