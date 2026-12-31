//! Отдача системе неиспользуемой памяти, пока окна не на виду.
//!
//! Когда главное окно свёрнуто или спрятано в трей, а мини-плеера нет,
//! программа один раз освобождает свой рабочий набор (только Windows):
//! страницы, к которым не обращаются, уходят из физической памяти, а нужные
//! возвращаются сами. При видимом окне этого не делается никогда.
//!
//! Зовётся из подписки по таймеру, не сразу: окно успевает доделать своё, а
//! быстрое «свернул и развернул» ничего не сбрасывает.
//!
//! На других платформах функция пустая.

use std::time::Duration;

/// Сколько окно должно пробыть не на виду до сброса.
pub const TRIM_AFTER: Duration = Duration::from_secs(3);

/// Пора ли сбрасывать: окно не на виду, мини-плеер закрыт, после последнего
/// показа ещё не сбрасывали, и запуск (проверка входа и подписки) окончен.
pub fn due(paused: bool, mini_open: bool, trimmed: bool, loading: bool) -> bool {
    paused && !mini_open && !trimmed && !loading
}

#[cfg(windows)]
pub use imp::release;

#[cfg(not(windows))]
pub fn release() {}

#[cfg(windows)]
#[allow(unsafe_code)]
mod imp {
    use windows_sys::Win32::System::ProcessStatus::K32EmptyWorkingSet;
    use windows_sys::Win32::System::Threading::GetCurrentProcess;

    /// Освобождает рабочий набор своего процесса. Отказ не важен: это лишь
    /// необязательная оптимизация.
    pub fn release() {
        // SAFETY: `GetCurrentProcess` отдаёт псевдодескриптор своего процесса
        // (закрывать его не нужно); `K32EmptyWorkingSet` указателей не берёт и
        // содержимое памяти не меняет: страницы подкачиваются по обращению.
        unsafe { K32EmptyWorkingSet(GetCurrentProcess()) };
    }
}
