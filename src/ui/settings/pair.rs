//! Строка карточки настроек: подпись слева, управление справа. Если подписи
//! рядом остаётся мало места, управление уходит под неё. Ширина управления
//! заранее не известна (переключатель, сегменты, ряд кнопок), поэтому решает
//! раскладка, а не вид.

use iced::advanced::layout::{self, Layout};
use iced::advanced::renderer;
use iced::advanced::widget::{self, Tree, Widget};
use iced::advanced::{Clipboard, Shell, overlay};
use iced::{Element, Event, Length, Point, Rectangle, Size, Theme, Vector, mouse};

use crate::ui::Message as App;

/// Уже этого подпись рядом с управлением не ставим.
const TEXT_MIN: f32 = 240.0;
/// Управление не шире этого (переключатель) всегда стоит рядом.
const SMALL: f32 = 64.0;
/// Промежутки: рядом и друг под другом.
const GAP: f32 = 24.0;
const ROW_GAP: f32 = 12.0;

/// Подпись `text` и её управление `control`.
pub fn pair<'a>(text: impl Into<Element<'a, App>>, control: Element<'a, App>) -> Element<'a, App> {
    Element::new(Pair {
        parts: [text.into(), control],
    })
}

struct Pair<'a> {
    parts: [Element<'a, App>; 2],
}

/// Сколько места остаётся подписи рядом с управлением шириной `control`;
/// `None` — управление встаёт под ней.
fn beside(width: f32, control: f32) -> Option<f32> {
    if control <= 0.0 {
        return Some(width);
    }
    let room = width - control - GAP;
    (control <= SMALL || room >= TEXT_MIN).then_some(room.max(0.0))
}

impl Widget<App, Theme, iced::Renderer> for Pair<'_> {
    fn children(&self) -> Vec<Tree> {
        self.parts.iter().map(Tree::new).collect()
    }

    fn diff(&self, tree: &mut Tree) {
        tree.diff_children(&self.parts);
    }

    fn size(&self) -> Size<Length> {
        Size::new(Length::Fill, Length::Shrink)
    }

    fn layout(
        &mut self,
        tree: &mut Tree,
        renderer: &iced::Renderer,
        limits: &layout::Limits,
    ) -> layout::Node {
        let width = limits.max().width;
        let [text, control] = &mut self.parts;
        let [text_tree, control_tree] = tree.children.as_mut_slice() else {
            return layout::Node::new(Size::ZERO);
        };
        let within = |width: f32| layout::Limits::new(Size::ZERO, Size::new(width, f32::INFINITY));
        let control = control
            .as_widget_mut()
            .layout(control_tree, renderer, &within(width));
        let side = control.size();
        let room = beside(width, side.width);
        let text = text
            .as_widget_mut()
            .layout(text_tree, renderer, &within(room.unwrap_or(width)));
        let caption = text.size();
        let (height, text_at, control_at) = if room.is_some() {
            let height = caption.height.max(side.height);
            (
                height,
                Point::new(0.0, (height - caption.height) / 2.0),
                Point::new(width - side.width, (height - side.height) / 2.0),
            )
        } else {
            (
                caption.height + ROW_GAP + side.height,
                Point::ORIGIN,
                Point::new(0.0, caption.height + ROW_GAP),
            )
        };
        layout::Node::with_children(
            Size::new(width, height),
            vec![text.move_to(text_at), control.move_to(control_at)],
        )
    }

    fn update(
        &mut self,
        tree: &mut Tree,
        event: &Event,
        layout: Layout<'_>,
        cursor: mouse::Cursor,
        renderer: &iced::Renderer,
        clipboard: &mut dyn Clipboard,
        shell: &mut Shell<'_, App>,
        viewport: &Rectangle,
    ) {
        for ((part, tree), layout) in self
            .parts
            .iter_mut()
            .zip(&mut tree.children)
            .zip(layout.children())
        {
            part.as_widget_mut().update(
                tree, event, layout, cursor, renderer, clipboard, shell, viewport,
            );
        }
    }

    fn draw(
        &self,
        tree: &Tree,
        renderer: &mut iced::Renderer,
        theme: &Theme,
        style: &renderer::Style,
        layout: Layout<'_>,
        cursor: mouse::Cursor,
        viewport: &Rectangle,
    ) {
        for ((part, tree), layout) in self.parts.iter().zip(&tree.children).zip(layout.children()) {
            part.as_widget()
                .draw(tree, renderer, theme, style, layout, cursor, viewport);
        }
    }

    fn mouse_interaction(
        &self,
        tree: &Tree,
        layout: Layout<'_>,
        cursor: mouse::Cursor,
        viewport: &Rectangle,
        renderer: &iced::Renderer,
    ) -> mouse::Interaction {
        self.parts
            .iter()
            .zip(&tree.children)
            .zip(layout.children())
            .map(|((part, tree), layout)| {
                part.as_widget()
                    .mouse_interaction(tree, layout, cursor, viewport, renderer)
            })
            .max()
            .unwrap_or_default()
    }

    fn operate(
        &mut self,
        tree: &mut Tree,
        layout: Layout<'_>,
        renderer: &iced::Renderer,
        operation: &mut dyn widget::Operation,
    ) {
        operation.container(None, layout.bounds());
        operation.traverse(&mut |operation| {
            for ((part, tree), layout) in self
                .parts
                .iter_mut()
                .zip(&mut tree.children)
                .zip(layout.children())
            {
                part.as_widget_mut()
                    .operate(tree, layout, renderer, operation);
            }
        });
    }

    fn overlay<'b>(
        &'b mut self,
        tree: &'b mut Tree,
        layout: Layout<'b>,
        renderer: &iced::Renderer,
        viewport: &Rectangle,
        translation: Vector,
    ) -> Option<overlay::Element<'b, App, Theme, iced::Renderer>> {
        overlay::from_children(
            &mut self.parts,
            tree,
            layout,
            renderer,
            viewport,
            translation,
        )
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn control_drops_below_when_the_caption_is_squeezed() {
        // Широкая страница: рядом.
        assert_eq!(beside(644.0, 270.0), Some(350.0));
        // Узкая: сегменты уходят под подпись, переключатель остаётся.
        assert_eq!(beside(392.0, 270.0), None);
        assert_eq!(beside(240.0, 44.0), Some(172.0));
        // Управления нет: подписи вся ширина.
        assert_eq!(beside(392.0, 0.0), Some(392.0));
        // Совсем тесно: ширина не уходит в минус.
        assert_eq!(beside(40.0, 44.0), Some(0.0));
    }
}
