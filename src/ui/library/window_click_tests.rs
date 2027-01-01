//! Щелчки по окну: что не должно перестраиваться, пока кнопку мыши держат, и
//! когда у окна нет полос для изменения размера. Окно не открывается: смотрим
//! дерево виджетов, которое построил бы iced.

use std::sync::Arc;

use iced::advanced::widget::{Tree, tree};

use super::trim_tests::playing_app;
use super::*;
use crate::ui::{App, Message as AppMessage, Screen};

/// Метки виджетов по порядку, с глубиной. iced хранит состояние виджета (в том
/// числе «кнопка нажата»), пока на его месте та же метка.
type Shape = Vec<(usize, tree::Tag)>;

fn collect(tree: &Tree, depth: usize, out: &mut Shape) {
    out.push((depth, tree.tag));
    for child in &tree.children {
        collect(child, depth + 1, out);
    }
}

fn shape(element: &Element<'_, AppMessage>) -> Shape {
    let mut out = Shape::new();
    collect(&Tree::new(element), 0, &mut out);
    out
}

fn window_shape(app: &App) -> Shape {
    shape(&app.view(app.window.expect("окна нет")))
}

fn library(app: &mut App) -> &mut Library {
    match &mut app.screen {
        Screen::Main(library) => library,
        _ => panic!("не главный экран"),
    }
}

// Уронит: спектр, который оживает вместе с фокусом, перестраивает плеер, и
// первый щелчок по его кнопкам в окне без фокуса пропадает.
#[test]
fn focus_and_spectrum_keep_widgets_in_place() {
    let cases = [
        (Section::Wave, false),
        (Section::Liked, false),
        (Section::Wave, true),
    ];
    for (section, fullscreen) in cases {
        let mut app = playing_app();
        let id = app.window.expect("окна нет");
        let tap = Arc::new(audio::Tap::default());
        let library_mut = library(&mut app);
        library_mut.section = section;
        library_mut.tap = Some(tap.clone());
        library_mut.fullscreen = anim::settled(fullscreen, anim::FULLSCREEN);
        let _ = app.update(AppMessage::Focus(id, false));
        let before = window_shape(&app);

        let _ = app.update(AppMessage::Focus(id, true));
        let tone: Vec<f32> = (0..4096).map(|i| (i as f32 * 0.14).sin()).collect();
        tap.feed_for_tests(&tone, 44_100);
        let start = Instant::now();
        for frame in 0..3 {
            let now = start + Duration::from_millis(30 * frame);
            let _ = app.update(AppMessage::Frame(now));
        }
        assert!(library(&mut app).spectrum.moving(), "спектр не ожил");

        let after = window_shape(&app);
        assert_eq!(before.len(), after.len(), "{section:?}, {fullscreen}");
        // Сменился один виджет: пустой слой под кнопками стал спектром.
        let changed = before.iter().zip(&after).filter(|(a, b)| a != b).count();
        assert_eq!(changed, 1, "{section:?}, {fullscreen}");
    }
}

/// Есть ли в окне полосы для изменения размера.
#[cfg(not(target_os = "macos"))]
fn has_resize_edges(app: &App) -> bool {
    let edges = shape(&crate::ui::resize_edges());
    window_shape(app).windows(edges.len()).any(|part| {
        let depth = part.first().map_or(0, |(depth, _)| *depth);
        part.iter()
            .map(|(level, tag)| (level.wrapping_sub(depth), *tag))
            .eq(edges.iter().copied())
    })
}

// Уронит: у развёрнутого окна курсор на краю обещает изменить размер; или
// обычное окно перестало меняться за край.
#[cfg(not(target_os = "macos"))]
#[test]
fn only_ordinary_window_has_resize_edges() {
    use iced::window::Mode;

    let mut app = playing_app();
    assert!(has_resize_edges(&app));
    let _ = app.update(AppMessage::Maximized(true));
    assert!(!has_resize_edges(&app));
    let _ = app.update(AppMessage::Maximized(false));
    assert!(has_resize_edges(&app));
    let _ = app.update(AppMessage::WindowMode(Mode::Fullscreen));
    assert!(!has_resize_edges(&app));
    let _ = app.update(AppMessage::WindowMode(Mode::Windowed));
    assert!(has_resize_edges(&app));
    // Развёрнутость узнаём при каждой смене размера: свёрнуто ли окно,
    // развёрнуто ли и какой у него режим.
    let size = iced::Size::new(1920.0, 1040.0);
    assert_eq!(app.update(AppMessage::WindowResized(size)).units(), 3);
}
