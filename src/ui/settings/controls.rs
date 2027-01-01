//! Элементы экрана настроек: шапка страницы, карточка, строка настройки,
//! переключатель, ползунок со значением и поле ввода.

use iced::widget::{column, container, row, slider, stack, text_input};
use iced::{Alignment, Border, Color, Element, Length, Padding};

use super::pair::pair;
use super::toggle::toggle;
use crate::ui::Message as App;
use crate::ui::icons::{Icon, icon};
use crate::ui::theme::{self, Style};
use crate::ui::widgets::{self, Size};

/// Высота поля ввода и строки в нём.
const FIELD_HEIGHT: f32 = 40.0;
const FIELD_LINE: f32 = 20.0;
/// Подпись со значением слева от ползунка (вмещает «−12,0 дБ»).
const VALUE_WIDTH: f32 = 72.0;
/// Поля карточки.
pub const CARD_PAD_Y: f32 = 14.0;
pub const CARD_PAD_X: f32 = 16.0;
/// Отступ вложенной строки: сверху от предыдущей и слева.
const SUB_TOP: f32 = 18.0;
const SUB_LEFT: f32 = 16.0;

/// Шапка страницы: название и пояснение.
pub fn header<'a>(title: &'a str, summary: &'a str) -> Element<'a, App> {
    column![
        theme::line(title, Style::Title, theme::text_primary()),
        theme::label(summary, Style::Body, theme::text_secondary()),
    ]
    .into()
}

/// Название настройки и пояснение под ним.
fn caption<'a>(title: &'a str, style: Style, hint: String) -> Element<'a, App> {
    let title = theme::label(title, style, theme::text_primary());
    if hint.is_empty() {
        return title.into();
    }
    column![
        title,
        theme::label(hint, Style::Secondary, theme::text_secondary()),
    ]
    .spacing(2)
    .into()
}

/// Строка настройки: заголовок с пояснением слева, управление справа (а если
/// рядом не помещается — под ними).
pub fn setting_row<'a>(
    title: &'a str,
    hint: String,
    control: Element<'a, App>,
) -> Element<'a, App> {
    pair(caption(title, Style::BodyStrong, hint), control)
}

/// Вложенная строка той же карточки: с отступом и заголовком полегче.
pub fn sub_row<'a>(title: &'a str, hint: String, control: Element<'a, App>) -> Element<'a, App> {
    nested(pair(caption(title, Style::BodyMedium, hint), control))
}

/// Место вложенной строки под предыдущей.
pub fn nested<'a>(content: impl Into<Element<'a, App>>) -> Element<'a, App> {
    container(content)
        .padding(Padding::default().top(SUB_TOP).left(SUB_LEFT))
        .into()
}

/// Переключатель настройки в цветах акцента.
pub fn switch<'a>(on: bool, on_toggle: impl Fn(bool) -> App + 'a) -> Element<'a, App> {
    switch_if(on, true, on_toggle)
}

/// Переключатель, который можно сделать неактивным.
pub fn switch_if<'a>(
    on: bool,
    enabled: bool,
    on_toggle: impl Fn(bool) -> App + 'a,
) -> Element<'a, App> {
    let on_toggle: Box<dyn Fn(bool) -> App + 'a> = Box::new(on_toggle);
    toggle(on, enabled.then_some(on_toggle))
}

/// Сегменты: выбор одного из нескольких значений. `on_select` без сообщения —
/// вариант недоступен.
pub fn segments<'a, T>(
    items: impl IntoIterator<Item = (T, &'a str)>,
    selected: T,
    on_select: impl Fn(T) -> Option<App>,
) -> Element<'a, App>
where
    T: Copy + PartialEq + 'a,
{
    let mut chosen = 0;
    let items: Vec<_> = items
        .into_iter()
        .enumerate()
        .map(|(index, (value, title))| {
            if value == selected {
                chosen = index;
            }
            (title.to_owned(), on_select(value))
        })
        .collect();
    widgets::segmented(items, chosen, true)
}

/// Ползунок со значением: слева подпись `value`, справа ползунок на всю
/// оставшуюся ширину (ширину строки задаёт вызывающий). `step` — шаг
/// значения, `on_release` — когда ползунок отпустили (запись в `config.toml`).
pub fn value_slider<'a>(
    value_text: String,
    range: std::ops::RangeInclusive<f32>,
    value: f32,
    step: f32,
    on_change: impl Fn(f32) -> App + 'a,
    on_release: Option<App>,
) -> Element<'a, App> {
    let mut bar = slider(range, value, on_change);
    if let Some(message) = on_release {
        bar = bar.on_release(message);
    }
    let bar = bar
        .step(step)
        .width(Length::Fill)
        .height(16)
        .style(|_, _| slider::Style {
            rail: slider::Rail {
                backgrounds: (theme::accent().into(), theme::surface_4().into()),
                width: 4.0,
                border: Border::default().rounded(2),
            },
            handle: slider::Handle {
                shape: slider::HandleShape::Circle { radius: 7.0 },
                background: theme::text_primary().into(),
                border_width: 0.0,
                border_color: Color::TRANSPARENT,
            },
        });
    row![
        container(theme::line(
            value_text,
            Style::Body,
            theme::text_secondary()
        ))
        .width(VALUE_WIDTH)
        .align_x(Alignment::End),
        bar,
    ]
    .spacing(12)
    .width(Length::Fill)
    .align_y(Alignment::Center)
    .into()
}

/// Что показывает поле ввода.
pub struct Field<'a> {
    pub id: Option<&'static str>,
    pub placeholder: &'a str,
    pub value: &'a str,
    /// Иконка слева от текста.
    pub icon: Option<Icon>,
    pub width: Length,
}

/// Поле ввода с заливкой, в фокусе рамка акцентом. `on_clear` —
/// крестик справа, пока в поле есть текст.
pub fn text_field<'a>(
    field: Field<'a>,
    on_input: impl Fn(String) -> App + 'a,
    on_clear: Option<App>,
) -> Element<'a, App> {
    input_field(field, FIELD_HEIGHT, on_input, None, on_clear)
}

/// [`text_field`] высотой `height`; `on_submit` — сообщение по Enter.
pub fn input_field<'a>(
    field: Field<'a>,
    height: f32,
    on_input: impl Fn(String) -> App + 'a,
    on_submit: Option<App>,
    on_clear: Option<App>,
) -> Element<'a, App> {
    let clearable = on_clear.is_some() && !field.value.is_empty();
    let left = if field.icon.is_some() { 40.0 } else { 14.0 };
    let right = if clearable { 40.0 } else { 14.0 };
    let mut input: text_input::TextInput<'a, App> = text_input(field.placeholder, field.value)
        .on_input(on_input)
        .size(14)
        .line_height(iced::widget::text::LineHeight::Absolute(iced::Pixels(
            FIELD_LINE,
        )))
        .padding(Padding {
            top: (height - FIELD_LINE) / 2.0,
            right,
            bottom: (height - FIELD_LINE) / 2.0,
            left,
        })
        .width(field.width)
        .on_submit_maybe(on_submit)
        .style(widgets::field_style);
    if let Some(id) = field.id {
        input = input.id(id);
    }
    let mut layers = stack![input].width(field.width).height(height);
    if let Some(name) = field.icon {
        let glyph: Element<'a, App> = icon(name, 18.0, theme::text_tertiary()).into();
        layers = layers.push(
            container(glyph)
                .height(height)
                .center_y(height)
                .padding(Padding::default().left(12)),
        );
    }
    if let (true, Some(message)) = (clearable, on_clear) {
        layers = layers.push(
            container(widgets::icon_button(
                Icon::Close,
                Size::S,
                false,
                Some(message),
            ))
            .width(Length::Fill)
            .height(height)
            .center_y(height)
            .align_x(Alignment::End)
            .padding(Padding::default().right(4)),
        );
    }
    layers.into()
}
