//! Главное окно не больше экрана.
//!
//! Окно просит 1280×800 логических единиц, а при масштабе 150 % это
//! 1920×1200 точек — больше экрана 1920×1080. В Wayland размер ограничивает
//! композитор, а winit 0.30 в X11 и Windows отдаёт его как есть: низ окна с
//! плеером уходит под панель задач и за экран. Масштаб 1.5 winit в X11
//! выбирает и сам, например для 15.6" Full HD.
//!
//! В Windows рабочая область известна заранее, и окно открывается сразу
//! нужного размера ([`prepare`]). В X11 монитор известен только у готового
//! окна: оно создаётся скрытым, уменьшается и показывается ([`show`]).

use iced::window;
use iced::{Point, Rectangle, Size, Task};

use super::win_dpi;
use crate::tray;

/// Наименьший размер главного окна.
pub const MIN_SIZE: Size = Size::new(960.0, 600.0);

/// Доля экрана, больше которой окно не занимает: место под панель задач.
const SHARE: f32 = 0.9;

/// Экран меньше этого — не настоящий: неизвестный монитор winit в X11
/// отдаёт как 1×1.
const SMALLEST_SCREEN: f32 = 200.0;

/// Уменьшенные размер окна и наименьший размер.
#[derive(Debug, Clone, Copy, PartialEq)]
struct Fitted {
    size: Size,
    min: Size,
}

/// Помещает окно в экран; все размеры в одних единицах. `None` — менять
/// нечего или экран неизвестен.
fn fitted(size: Size, min: Size, screen: Size) -> Option<Fitted> {
    let known = |side: f32| side.is_finite() && side >= SMALLEST_SCREEN;
    if !known(screen.width) || !known(screen.height) {
        return None;
    }
    let limit = Size::new(screen.width * SHARE, screen.height * SHARE);
    let fit = |side: Size| Size::new(side.width.min(limit.width), side.height.min(limit.height));
    let result = Fitted {
        size: fit(size),
        min: fit(min),
    };
    (result != Fitted { size, min }).then_some(result)
}

/// Окно X11: его размер winit не ограничивает, а скрыть и показать можно.
fn x11() -> bool {
    cfg!(all(unix, not(target_os = "macos"))) && !tray::hide_by_closing()
}

/// Готовит настройки главного окна перед `window::open`; `scale` — масштаб
/// программы. Заданное явно место (отладочный хук) не трогает.
pub fn prepare(mut settings: window::Settings, scale: f32) -> window::Settings {
    if matches!(settings.position, window::Position::Specific(_)) {
        return settings;
    }
    if x11() {
        // Покажет `show`, когда размер будет подогнан.
        settings.visible = false;
        return settings;
    }
    match win_dpi::primary_work_area() {
        Some(area) => in_work_area(settings, scale, area),
        None => settings,
    }
}

/// Окно, которое не помещается в рабочую область `area` (логические
/// единицы), уменьшается и ставится посередине неё.
fn in_work_area(mut settings: window::Settings, scale: f32, area: Rectangle) -> window::Settings {
    // iced умножает `size` на масштаб программы, а `min_size` — нет.
    let requested = Size::new(settings.size.width * scale, settings.size.height * scale);
    let min = settings.min_size.unwrap_or(MIN_SIZE);
    let Some(fit) = fitted(requested, min, area.size()) else {
        return settings;
    };
    settings.size = Size::new(fit.size.width / scale, fit.size.height / scale);
    settings.min_size = Some(fit.min);
    // Не `Centered`: iced считает середину по размеру без масштаба программы и
    // по всему монитору, а не по рабочей области.
    settings.position = window::Position::Specific(Point::new(
        area.x + (area.width - fit.size.width) / 2.0,
        area.y + (area.height - fit.size.height) / 2.0,
    ));
    settings
}

/// Подгоняет под монитор открытое скрытым окно X11 и показывает его. На
/// других платформах ничего не делает.
pub fn show<T: Send + 'static>(id: window::Id, scale: f32) -> Task<T> {
    if !x11() {
        return Task::none();
    }
    window::monitor_size(id).then(move |screen| {
        // Показать нужно в любом случае, иначе программа «не запустится».
        let Some(screen) = screen else {
            return window::set_mode(id, window::Mode::Windowed);
        };
        window::size(id).then(move |size| {
            shrink(id, scale, size, screen).chain(window::set_mode(id, window::Mode::Windowed))
        })
    })
}

/// Уменьшает окно под монитор. Размеры окна и монитора — в единицах iced, то
/// есть без масштаба программы: `resize` и `set_min_size` берут их же.
fn shrink<T: Send + 'static>(id: window::Id, scale: f32, size: Size, screen: Size) -> Task<T> {
    let logical = |side: Size| Size::new(side.width * scale, side.height * scale);
    let units = |side: Size| Size::new(side.width / scale, side.height / scale);
    let Some(fit) = fitted(logical(size), MIN_SIZE, logical(screen)) else {
        return Task::none();
    };
    window::set_min_size(id, Some(units(fit.min))).chain(window::resize(id, units(fit.size)))
}

#[cfg(test)]
mod tests {
    use super::*;

    const WANTED: Size = Size::new(1280.0, 800.0);

    fn fit_to(width: f32, height: f32) -> Option<Fitted> {
        fitted(WANTED, MIN_SIZE, Size::new(width, height))
    }

    fn close(a: Size, b: Size) -> bool {
        (a.width - b.width).abs() < 0.01 && (a.height - b.height).abs() < 0.01
    }

    fn settings() -> window::Settings {
        window::Settings {
            size: WANTED,
            min_size: Some(MIN_SIZE),
            ..window::Settings::default()
        }
    }

    #[test]
    fn large_screens_are_untouched() {
        // Full HD 100 % и QHD.
        assert_eq!(fit_to(1920.0, 1080.0), None);
        assert_eq!(fit_to(2560.0, 1440.0), None);
    }

    #[test]
    fn full_hd_at_150_percent() {
        let fit = fit_to(1280.0, 720.0).unwrap();
        assert!(close(fit.size, Size::new(1152.0, 648.0)));
        assert_eq!(fit.min, MIN_SIZE);
    }

    #[test]
    fn small_laptop() {
        let fit = fit_to(1366.0, 768.0).unwrap();
        assert!(close(fit.size, Size::new(1229.4, 691.2)));
        assert_eq!(fit.min, MIN_SIZE);
    }

    #[test]
    fn minimum_shrinks_on_tiny_screen() {
        // Full HD 200 %.
        let fit = fit_to(960.0, 540.0).unwrap();
        assert!(close(fit.size, Size::new(864.0, 486.0)));
        assert!(close(fit.min, Size::new(864.0, 486.0)));
    }

    #[test]
    fn unknown_screen_changes_nothing() {
        assert_eq!(fit_to(1.0, 1.0), None);
        assert_eq!(fit_to(0.0, 0.0), None);
        assert_eq!(fit_to(f32::NAN, 720.0), None);
        assert_eq!(fit_to(1280.0, f32::INFINITY), None);
    }

    #[test]
    fn work_area_shrinks_and_centers() {
        // Панель задач сверху: рабочая область начинается ниже нуля экрана.
        let area = Rectangle::new(Point::new(0.0, 40.0), Size::new(1280.0, 680.0));
        for scale in [1.0, 1.25] {
            let result = in_work_area(settings(), scale, area);
            // В точках размер один и тот же при любом масштабе программы.
            let logical = Size::new(result.size.width * scale, result.size.height * scale);
            assert!(close(logical, Size::new(1152.0, 612.0)));
            assert_eq!(result.min_size, Some(MIN_SIZE));
            let window::Position::Specific(point) = result.position else {
                panic!("место не задано");
            };
            assert!((point.x - 64.0).abs() < 0.01 && (point.y - 74.0).abs() < 0.01);
        }
    }

    #[test]
    fn fitting_window_stays_as_is() {
        let area = Rectangle::new(Point::ORIGIN, Size::new(1920.0, 1040.0));
        let result = in_work_area(settings(), 1.0, area);
        assert_eq!(result.size, WANTED);
        assert!(matches!(result.position, window::Position::Default));
    }

    #[test]
    fn explicit_place_is_kept() {
        let mut wanted = settings();
        wanted.size = Size::new(5000.0, 4000.0);
        wanted.position = window::Position::Specific(Point::new(-9000.0, 0.0));
        let result = prepare(wanted, 1.0);
        assert_eq!(result.size, Size::new(5000.0, 4000.0));
        assert!(result.visible);
    }
}
