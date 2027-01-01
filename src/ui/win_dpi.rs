//! Обход двух ошибок winit 0.30 с окном (только Windows): свой обработчик
//! сообщений поверх winit.
//!
//! Два монитора с разным масштабом (rust-windowing/winit, 4041 и 4600): в Windows 11
//! окно, которое тащат на монитор с другим масштабом, растёт с каждым
//! движением мыши. На `WM_DPICHANGED` система предлагает готовый
//! прямоугольник, а winit считает свой и «подталкивает» окно обратно на
//! прежний монитор. Масштаб меняется снова, и всё идёт по кругу.
//! Исправление есть только в предварительных версиях winit 0.31.
//!
//! Пока winit разбирает `WM_DPICHANGED`, его новое место окна заменяется
//! предложенным системой, как и советует документация Windows. В Windows 10
//! расчёт winit верный, там его не меняем.
//!
//! Перетаскивание: когда окно начинают тянуть за заголовок или край, winit
//! помечает это у себя и снимает пометку только на `WM_EXITSIZEMOVE`, а с
//! пометкой новое перетаскивание не начинает. Если система тянуть не стала
//! (развёрнутое окно за край не растянуть, кнопку мыши уже отпустили), этого
//! сообщения нет, и окно не сдвинуть до перезапуска программы. Обработчик
//! замечает такое нажатие и шлёт `WM_EXITSIZEMOVE` сам.
//!
//! Ещё здесь [`pull_to_screen`]: окно, которое открылось за пределами всех
//! мониторов (второй отключили), возвращается на экран, и
//! [`primary_work_area`]: место под окно на основном мониторе (см. `fit`).
//!
//! На других платформах функции пустые.

#[cfg(windows)]
pub use imp::{install, primary_work_area, pull_to_screen};

#[cfg(not(windows))]
pub fn install(_hwnd: isize) {}

#[cfg(not(windows))]
pub fn pull_to_screen(_hwnd: isize) {}

#[cfg(not(windows))]
pub fn primary_work_area() -> Option<iced::Rectangle> {
    None
}

#[cfg(windows)]
#[allow(unsafe_code)]
mod imp {
    use std::cell::Cell;
    use std::ffi::c_void;
    use std::ptr::null_mut;

    use iced::{Point, Rectangle, Size};
    use windows_sys::Wdk::System::SystemServices::RtlGetVersion;
    use windows_sys::Win32::Foundation::{HWND, LPARAM, LRESULT, POINT, RECT, WPARAM};
    use windows_sys::Win32::Graphics::Gdi::{
        GetMonitorInfoW, MONITOR_DEFAULTTONEAREST, MONITOR_DEFAULTTONULL, MONITOR_DEFAULTTOPRIMARY,
        MONITORINFO, MonitorFromPoint, MonitorFromWindow,
    };
    use windows_sys::Win32::System::SystemInformation::OSVERSIONINFOW;
    use windows_sys::Win32::UI::HiDpi::{GetDpiForMonitor, MDT_EFFECTIVE_DPI};
    use windows_sys::Win32::UI::Shell::{DefSubclassProc, RemoveWindowSubclass, SetWindowSubclass};
    use windows_sys::Win32::UI::WindowsAndMessaging::{
        GetWindowRect, SET_WINDOW_POS_FLAGS, SWP_FRAMECHANGED, SWP_HIDEWINDOW, SWP_NOACTIVATE,
        SWP_NOMOVE, SWP_NOSIZE, SWP_NOZORDER, SWP_SHOWWINDOW, SendMessageW, SetWindowPos,
        WINDOWPOS, WM_DPICHANGED, WM_EXITSIZEMOVE, WM_NCDESTROY, WM_NCLBUTTONDOWN,
        WM_WINDOWPOSCHANGING,
    };

    /// Номер обработчика: свой, чтобы не спутать с чужими.
    const SUBCLASS_ID: usize = 0x504C_4450;
    /// Первая сборка Windows 11.
    const WINDOWS_11: u32 = 22_000;

    thread_local! {
        /// Прямоугольник, предложенный системой, пока winit разбирает
        /// `WM_DPICHANGED`.
        static SUGGESTED: Cell<Option<RECT>> = const { Cell::new(None) };
        /// Пока разбиралось нажатие на рамку, пришло `WM_EXITSIZEMOVE`.
        static DRAG_ENDED: Cell<bool> = const { Cell::new(false) };
    }

    /// HWND из числа: оно получено из `raw_window_handle`.
    fn handle(raw: isize) -> HWND {
        std::ptr::with_exposed_provenance_mut::<c_void>(raw.cast_unsigned())
    }

    /// Windows 11 или новее. Версия неизвестна — считаем, что да: предложенный
    /// системой прямоугольник верен везде, в Windows 10 он лишь немного сдвигает
    /// окно относительно курсора.
    fn windows_11() -> bool {
        // SAFETY: структура из целых чисел, нули для неё допустимы.
        let mut info: OSVERSIONINFOW = unsafe { std::mem::zeroed() };
        info.dwOSVersionInfoSize = u32::try_from(size_of::<OSVERSIONINFOW>()).unwrap_or_default();
        // SAFETY: указатель на свою структуру с заполненным размером.
        let status = unsafe { RtlGetVersion(&raw mut info) };
        status < 0 || info.dwBuildNumber >= WINDOWS_11
    }

    /// Ставит обработчик на окно. Повторный вызов для того же окна ничего не
    /// меняет. Вызывать на потоке окна.
    pub fn install(hwnd: isize) {
        if hwnd == 0 {
            return;
        }
        let fix_dpi = usize::from(windows_11());
        // SAFETY: окно живо (handle только что получен от iced) и принадлежит
        // этому потоку; `on_message` — функция с нужной сигнатурой. Неудача не
        // страшна: остаётся поведение winit.
        unsafe { SetWindowSubclass(handle(hwnd), Some(on_message), SUBCLASS_ID, fix_dpi) };
    }

    /// Это перестановка с новым размером и местом, а не показ, скрытие или
    /// смена рамки.
    fn plain_resize(flags: SET_WINDOW_POS_FLAGS) -> bool {
        flags & (SWP_NOSIZE | SWP_NOMOVE | SWP_FRAMECHANGED | SWP_SHOWWINDOW | SWP_HIDEWINDOW) == 0
    }

    /// Место окна по прямоугольнику системы: x, y, ширина, высота. `None` —
    /// прямоугольник пустой или winit размер не меняет (развёрнутое и
    /// полноэкранное окно): тогда решает winit.
    fn replacement(suggested: RECT, current: RECT, wanted: (i32, i32)) -> Option<[i32; 4]> {
        let size = |rect: RECT| {
            (
                rect.right.saturating_sub(rect.left),
                rect.bottom.saturating_sub(rect.top),
            )
        };
        let (width, height) = size(suggested);
        if width <= 0 || height <= 0 || wanted == size(current) {
            return None;
        }
        Some([suggested.left, suggested.top, width, height])
    }

    /// Обработчик поверх winit: всё передаёт дальше. Меняет только новое место
    /// окна внутри `WM_DPICHANGED` (если `fix_dpi` не ноль) и завершает
    /// перетаскивание, которое система не начала.
    unsafe extern "system" fn on_message(
        hwnd: HWND,
        message: u32,
        wparam: WPARAM,
        lparam: LPARAM,
        _id: usize,
        fix_dpi: usize,
    ) -> LRESULT {
        match message {
            WM_NCLBUTTONDOWN => {
                DRAG_ENDED.set(false);
                // SAFETY: передаём то же сообщение следующему обработчику. Всё
                // перетаскивание, до отпущенной кнопки, идёт внутри этого вызова.
                let result = unsafe { DefSubclassProc(hwnd, message, wparam, lparam) };
                if !DRAG_ENDED.get() {
                    // SAFETY: сообщение своему окну, указателей в нём нет.
                    unsafe { SendMessageW(hwnd, WM_EXITSIZEMOVE, 0, 0) };
                }
                return result;
            }
            WM_EXITSIZEMOVE => DRAG_ENDED.set(true),
            WM_DPICHANGED if fix_dpi != 0 && lparam != 0 => {
                // SAFETY: у `WM_DPICHANGED` lParam — указатель на RECT, живой до
                // конца обработки сообщения.
                let suggested = unsafe { *(lparam as *const RECT) };
                // Сообщение может прийти внутри прежнего: старое значение вернём.
                let outer = SUGGESTED.with(|cell| cell.replace(Some(suggested)));
                // SAFETY: передаём то же сообщение следующему обработчику.
                let result = unsafe { DefSubclassProc(hwnd, message, wparam, lparam) };
                SUGGESTED.with(|cell| cell.set(outer));
                return result;
            }
            WM_WINDOWPOSCHANGING if lparam != 0 => {
                if let Some(suggested) = SUGGESTED.with(Cell::get) {
                    // SAFETY: у `WM_WINDOWPOSCHANGING` lParam — указатель на
                    // WINDOWPOS, который разрешено менять.
                    let pos = unsafe { &mut *(lparam as *mut WINDOWPOS) };
                    // SAFETY: структура из целых чисел.
                    let mut current: RECT = unsafe { std::mem::zeroed() };
                    // SAFETY: указатель на свою структуру.
                    let known = unsafe { GetWindowRect(hwnd, &raw mut current) } != 0;
                    if known
                        && plain_resize(pos.flags)
                        && let Some([x, y, width, height]) =
                            replacement(suggested, current, (pos.cx, pos.cy))
                    {
                        (pos.x, pos.y, pos.cx, pos.cy) = (x, y, width, height);
                        // Прямоугольник — на одну перестановку.
                        SUGGESTED.with(|cell| cell.set(None));
                    }
                }
            }
            WM_NCDESTROY => {
                // SAFETY: снимаем свой же обработчик с умирающего окна.
                unsafe { RemoveWindowSubclass(hwnd, Some(on_message), SUBCLASS_ID) };
            }
            _ => {}
        }
        // SAFETY: передаём то же сообщение следующему обработчику.
        unsafe { DefSubclassProc(hwnd, message, wparam, lparam) }
    }

    /// Рабочая область (без панели задач) основного монитора в логических
    /// единицах. Процесс уже DPI-aware: winit делает это, создавая цикл
    /// событий, то есть до `App::boot`.
    pub fn primary_work_area() -> Option<Rectangle> {
        // SAFETY: структура из целых чисел, нули для неё допустимы.
        let mut info: MONITORINFO = unsafe { std::mem::zeroed() };
        info.cbSize = u32::try_from(size_of::<MONITORINFO>()).unwrap_or_default();
        // SAFETY: запрос по точке, без условий; основной монитор есть всегда.
        let monitor = unsafe { MonitorFromPoint(POINT { x: 0, y: 0 }, MONITOR_DEFAULTTOPRIMARY) };
        // SAFETY: указатель на свою структуру с заполненным размером.
        if unsafe { GetMonitorInfoW(monitor, &raw mut info) } == 0 {
            return None;
        }
        let (mut dpi_x, mut dpi_y) = (0_u32, 0_u32);
        // SAFETY: указатели на свои числа; неудачу показывает код возврата.
        let status =
            unsafe { GetDpiForMonitor(monitor, MDT_EFFECTIVE_DPI, &raw mut dpi_x, &raw mut dpi_y) };
        if status < 0 || dpi_x == 0 {
            return None;
        }
        // Координаты экрана и DPI малы: потерь при переводе нет.
        let scale = dpi_x as f32 / 96.0;
        let logical = |points: i32| points as f32 / scale;
        let work = info.rcWork;
        Some(Rectangle::new(
            Point::new(logical(work.left), logical(work.top)),
            Size::new(
                logical(work.right.saturating_sub(work.left)),
                logical(work.bottom.saturating_sub(work.top)),
            ),
        ))
    }

    /// Место окна размером `size` посередине рабочей области `work`; что не
    /// влезает, прижимается к левому верхнему углу.
    fn centered(work: RECT, size: (i32, i32)) -> (i32, i32) {
        let middle = |start: i32, end: i32, size: i32| {
            start.saturating_add((end.saturating_sub(start).saturating_sub(size) / 2).max(0))
        };
        (
            middle(work.left, work.right, size.0),
            middle(work.top, work.bottom, size.1),
        )
    }

    /// Окно не видно ни на одном мониторе — ставит его посередине ближайшего.
    pub fn pull_to_screen(hwnd: isize) {
        let hwnd = handle(hwnd);
        // SAFETY: запрос по handle окна; недействительный даст null.
        if !unsafe { MonitorFromWindow(hwnd, MONITOR_DEFAULTTONULL) }.is_null() {
            return;
        }
        // SAFETY: структуры из целых чисел, нули для них допустимы.
        let (mut info, mut rect): (MONITORINFO, RECT) = unsafe { std::mem::zeroed() };
        info.cbSize = u32::try_from(size_of::<MONITORINFO>()).unwrap_or_default();
        // SAFETY: указатели на свои структуры; ошибки проверены.
        let known = unsafe {
            let monitor = MonitorFromWindow(hwnd, MONITOR_DEFAULTTONEAREST);
            GetMonitorInfoW(monitor, &raw mut info) != 0 && GetWindowRect(hwnd, &raw mut rect) != 0
        };
        if !known {
            return;
        }
        let size = (
            rect.right.saturating_sub(rect.left),
            rect.bottom.saturating_sub(rect.top),
        );
        let (x, y) = centered(info.rcWork, size);
        // SAFETY: двигаем своё окно, размер и порядок окон прежние.
        unsafe {
            SetWindowPos(
                hwnd,
                null_mut(),
                x,
                y,
                0,
                0,
                SWP_NOSIZE | SWP_NOZORDER | SWP_NOACTIVATE,
            )
        };
    }

    #[cfg(test)]
    mod tests {
        use std::ptr::null;

        use windows_sys::Win32::UI::WindowsAndMessaging::{
            CreateWindowExW, DefWindowProcW, DestroyWindow, HTCAPTION, HTLEFT, RegisterClassW,
            WNDCLASSW,
        };

        use super::*;

        thread_local! {
            /// Сколько раз окно из теста получило `WM_EXITSIZEMOVE`.
            static ENDED: Cell<u32> = const { Cell::new(0) };
        }

        /// Окно вместо winit: заголовок система «протянула» и закончила сама, а
        /// за край развёрнутого окна тянуть не стала — ничего не прислала.
        unsafe extern "system" fn fake_winit(
            hwnd: HWND,
            message: u32,
            wparam: WPARAM,
            lparam: LPARAM,
        ) -> LRESULT {
            match message {
                WM_NCLBUTTONDOWN => {
                    if wparam == HTCAPTION as usize {
                        // SAFETY: сообщение своему окну без указателей.
                        unsafe { SendMessageW(hwnd, WM_EXITSIZEMOVE, 0, 0) };
                    }
                    0
                }
                WM_EXITSIZEMOVE => {
                    ENDED.set(ENDED.get() + 1);
                    0
                }
                // SAFETY: остальное — обычная обработка окна.
                _ => unsafe { DefWindowProcW(hwnd, message, wparam, lparam) },
            }
        }

        // Уронит: окно, которое система не стала тянуть, остаётся для winit
        // «перетаскиваемым», и больше его не сдвинуть; либо обычное
        // перетаскивание заканчивается дважды.
        #[test]
        fn refused_drag_is_ended_once() {
            let name: Vec<u16> = "PlastinkaDragTest\0".encode_utf16().collect();
            let class = WNDCLASSW {
                lpfnWndProc: Some(fake_winit),
                lpszClassName: name.as_ptr(),
                // SAFETY: остальные поля — числа и указатели, нули допустимы.
                ..unsafe { std::mem::zeroed() }
            };
            // SAFETY: класс и имя живут до конца вызовов; окно не показывается и
            // принадлежит этому потоку.
            let hwnd = unsafe {
                RegisterClassW(&raw const class);
                CreateWindowExW(
                    0,
                    name.as_ptr(),
                    null(),
                    0,
                    0,
                    0,
                    0,
                    0,
                    null_mut(),
                    null_mut(),
                    null_mut(),
                    null(),
                )
            };
            assert!(!hwnd.is_null());
            install(hwnd.expose_provenance().cast_signed());
            for area in [HTLEFT, HTCAPTION, HTLEFT] {
                ENDED.set(0);
                // SAFETY: сообщение своему окну без указателей.
                unsafe { SendMessageW(hwnd, WM_NCLBUTTONDOWN, area as usize, 0) };
                assert_eq!(ENDED.get(), 1, "нажатие на {area}");
            }
            // SAFETY: своё окно, больше не нужно.
            unsafe { DestroyWindow(hwnd) };
        }

        fn rect(left: i32, top: i32, width: i32, height: i32) -> RECT {
            RECT {
                left,
                top,
                right: left + width,
                bottom: top + height,
            }
        }

        #[test]
        fn system_rect_replaces_winit_one() {
            // 125 % → 100 %: winit хочет 320×440, но на старом мониторе.
            let suggested = rect(-300, 50, 320, 440);
            let current = rect(-200, 50, 400, 550);
            assert_eq!(
                replacement(suggested, current, (320, 440)),
                Some([-300, 50, 320, 440])
            );
            // Развёрнутое окно winit не меняет: не вмешиваемся.
            assert_eq!(replacement(suggested, current, (400, 550)), None);
            // Пустой прямоугольник не берём.
            assert_eq!(replacement(rect(0, 0, 0, 440), current, (320, 440)), None);
        }

        #[test]
        fn only_plain_moves_are_changed() {
            assert!(plain_resize(SWP_NOZORDER | SWP_NOACTIVATE));
            assert!(!plain_resize(SWP_NOSIZE | SWP_NOZORDER));
            assert!(!plain_resize(SWP_NOMOVE));
            assert!(!plain_resize(SWP_FRAMECHANGED));
        }

        #[test]
        fn lost_window_is_centered() {
            assert_eq!(centered(rect(0, 0, 1920, 1040), (320, 440)), (800, 300));
            assert_eq!(
                centered(rect(-1920, 0, 1920, 1040), (320, 440)),
                (-1120, 300)
            );
            // Окно больше экрана — к углу.
            assert_eq!(centered(rect(100, 50, 200, 200), (320, 440)), (100, 50));
        }
    }
}
