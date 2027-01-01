//! Скрытие программы в macOS: окна уходят, музыка играет, щелчок по значку в
//! доке возвращает всё на место.
//!
//! Прячем программу целиком (как Cmd+H), а не одно окно. Скрытое окно
//! (`Mode::Hidden`) док не вернул бы: о щелчке по значку macOS сообщает
//! делегату приложения, а winit это событие не отдаёт. Скрытую программу
//! система показывает сама.

/// Как часто спрятанная программа проверяет, не вернули ли её.
pub const CHECK_EVERY: std::time::Duration = std::time::Duration::from_millis(500);

/// За сколько возвращённая программа успевает показать окна.
pub const SHOWS_IN: std::time::Duration = std::time::Duration::from_millis(100);

/// Есть ли откуда вернуть спрятанное окно без значка в трее.
pub const RETURNS_WINDOW: bool = cfg!(target_os = "macos");

#[cfg(target_os = "macos")]
pub fn hide() {
    objc2_app_kit::NSRunningApplication::currentApplication().hide();
}

#[cfg(target_os = "macos")]
pub fn unhide() {
    objc2_app_kit::NSRunningApplication::currentApplication().unhide();
}

/// Программа всё ещё скрыта?
#[cfg(target_os = "macos")]
pub fn is_hidden() -> bool {
    objc2_app_kit::NSRunningApplication::currentApplication().isHidden()
}

#[cfg(not(target_os = "macos"))]
pub fn hide() {}

#[cfg(not(target_os = "macos"))]
pub fn unhide() {}

#[cfg(not(target_os = "macos"))]
pub fn is_hidden() -> bool {
    false
}
