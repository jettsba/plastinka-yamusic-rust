//! Громкость колесом и тачпадом над плеером.
//!
//! Щелчок колеса — шаг [`STEP`]. Тачпад шлёт десятки мелких событий на одно
//! движение пальцев, поэтому у него громкость идёт за пройденным путём.
//!
//! В macOS с «естественной» прокруткой знак перевёрнут: пальцы идут вверх, а
//! список едет вниз. Для громкости это наоборот, поэтому знак возвращаем.

use std::sync::atomic::{AtomicBool, Ordering};

use iced::mouse::ScrollDelta;

/// Шаг громкости на щелчок колеса.
const STEP: f32 = 0.05;
/// Путь пальцев по тачпаду на всю громкость, логические пиксели.
const FULL_SWIPE: f32 = 500.0;

/// В системе включена «естественная» прокрутка.
static NATURAL: AtomicBool = AtomicBool::new(cfg!(target_os = "macos"));

/// На сколько изменить громкость (вверх — плюс).
pub fn volume_change(delta: ScrollDelta) -> f32 {
    change(delta, NATURAL.load(Ordering::Relaxed))
}

fn change(delta: ScrollDelta, natural: bool) -> f32 {
    let up = match delta {
        // Только вбок: `copysign` сделал бы из нуля целый шаг.
        ScrollDelta::Lines { y: 0.0, .. } => 0.0,
        ScrollDelta::Lines { y, .. } => STEP.copysign(y),
        ScrollDelta::Pixels { y, .. } => y / FULL_SWIPE,
    };
    if natural { -up } else { up }
}

/// Узнаёт направление прокрутки в настройках macOS, в своём потоке. Без ответа
/// остаётся «естественная»: она включена в системе по умолчанию.
#[cfg(target_os = "macos")]
pub fn detect() {
    let read = || {
        let answer = std::process::Command::new("/usr/bin/defaults")
            .args(["read", "-g", "com.apple.swipescrolldirection"])
            .output();
        if let Ok(answer) = answer
            && answer.stdout.trim_ascii() == b"0"
        {
            NATURAL.store(false, Ordering::Relaxed);
        }
    };
    // Поток не создался — направление останется по умолчанию.
    drop(
        std::thread::Builder::new()
            .name("scroll-direction".to_owned())
            .spawn(read),
    );
}

#[cfg(not(target_os = "macos"))]
pub fn detect() {}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn touchpad_follows_the_path_and_wheel_steps() {
        let wheel = |y| ScrollDelta::Lines { x: 0.0, y };
        let pad = |y| ScrollDelta::Pixels { x: 0.0, y };
        // Щелчок — шаг, какой бы ни была величина.
        assert_eq!(change(wheel(1.0), false), STEP);
        assert_eq!(change(wheel(-3.0), false), -STEP);
        assert_eq!(change(wheel(0.0), false), 0.0);
        // Сто мелких событий дают столько же, сколько одно на тот же путь.
        let small: f32 = (0..100).map(|_| change(pad(1.0), false)).sum();
        assert!((small - change(pad(100.0), false)).abs() < 1e-4);
        assert_eq!(change(pad(FULL_SWIPE), false), 1.0);
        // Естественная прокрутка: знак обратный.
        assert_eq!(change(pad(-FULL_SWIPE), true), 1.0);
        assert_eq!(change(wheel(-1.0), true), STEP);
    }
}
