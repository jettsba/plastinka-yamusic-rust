//! Ядро плагина: состояния программы, переходы и что уходит панели. Ни сети,
//! ни stdin здесь нет: на входе события ([`Event`]), на выходе строки в
//! [`Write`] и список работ ([`Job`]) для того, кто их выполняет. Переходы —
//! как у окна (`ui/mod.rs`).

use std::io::{self, Write};
use std::sync::Arc;
use std::time::{Duration, Instant};

use iced::Task;

use super::super::library::{Effect, Library, Message};
use super::super::{Failure, FailureKind, OFFLINE_RETRY, gate};
use super::proto::{self, Command, Login, Outgoing, Screen};
use crate::api::{self, AccountStatus, AudioQuality};
use crate::auth::{DeviceCode, OAuthApp};
use crate::player as audio;
use crate::player::eq::EqState;
use crate::plugins::PluginSettings;
use crate::storage::token::StoredToken;
use crate::texts::sentence;

/// Строк в группе списка: сразу и прибавка по `more`; больше предела не шлём.
const PAGE: usize = 50;
const PAGE_MAX: usize = 500;
/// Высота «окна» для библиотеки: список всё равно режется по `limit`.
const HEIGHT: f32 = 800.0;
/// Хранилище при загрузке приставки появляется не сразу: сколько раз его
/// перечитать и с какой паузой.
const REREADS: u8 = 12;
const REREAD_EVERY: Duration = Duration::from_secs(10);
/// Расхождение позиции с той, что насчитает панель, после которого шлём новую.
const DRIFT: f64 = 1.0;

const NO_STORE: &str =
    "Хранилище паролей недоступно, поэтому вход будет действовать до перезагрузки.";
const RELOGIN: &str = "Вход больше не действует. Войдите заново.";
const REJECTED: &str = "Яндекс выдал токен, но сервис музыки его не принимает. Токен не сохранён.";

/// Настройки из `config.toml`, которые нужны новой библиотеке.
#[derive(Default)]
pub struct Settings {
    pub plugins: PluginSettings,
    pub quality: AudioQuality,
    pub normalize: bool,
    pub eq: EqState,
    pub wave: api::WaveSettings,
}

/// Чем кончилось чтение токена из хранилища.
pub enum Stored {
    Token(Arc<StoredToken>),
    Empty,
    /// Хранилище ответило ошибкой: его можно перечитать позже.
    Failed,
    /// Не ответило вовсе: повторять незачем.
    Hung,
}

/// Всё, что происходит с программой. Итоги работ и сообщения библиотеки несут
/// номер поколения: чужие пропускаются. Без `Debug`: внутри токен.
pub enum Event {
    Command(Command),
    /// Конец stdin или сигнал: завершаемся.
    Closed,
    Stored(u64, Stored),
    Code(u64, Result<(Arc<OAuthApp>, Arc<DeviceCode>), Failure>),
    Token(u64, Result<Arc<StoredToken>, Failure>),
    LoginChecked(u64, Arc<StoredToken>, Result<AccountStatus, Failure>),
    /// Сохранился ли токен.
    Saved(u64, Arc<StoredToken>, Option<AccountStatus>, bool),
    Checked(u64, Arc<StoredToken>, Result<AccountStatus, Failure>),
    Deleted(u64, Arc<StoredToken>, Result<(), Failure>),
    Library(u64, Message),
}

/// Что ядро просит выполнить.
pub enum Job {
    LoadToken(u64),
    RequestCode(u64),
    Wait(u64, Arc<OAuthApp>, Arc<DeviceCode>),
    LoginCheck(u64, Arc<StoredToken>),
    Save(u64, Arc<StoredToken>, Option<AccountStatus>),
    Check(u64, Arc<StoredToken>),
    Delete(u64, Arc<StoredToken>),
    Revoke(Arc<StoredToken>),
    ForgetHistory,
    RemoveQueue,
    Library(u64, Task<Message>),
    Audio(u64, audio::Events),
}

/// Шаг входа.
enum Step {
    Idle(Option<String>),
    Requesting,
    Waiting {
        code: Arc<DeviceCode>,
        until: Instant,
    },
    Finishing(Option<Arc<DeviceCode>>),
    Expired,
    Failed(String),
}

enum Stage {
    Starting,
    Login(Step),
    Checking,
    Paywall {
        token: Arc<StoredToken>,
        status: AccountStatus,
        checking: bool,
        error: Option<String>,
    },
    Problem {
        token: Arc<StoredToken>,
        title: &'static str,
        text: String,
        retry_at: Option<Instant>,
    },
    Main(Box<Library>),
}

pub struct Core<W: Write> {
    out: W,
    http: Option<reqwest::Client>,
    settings: Settings,
    stage: Stage,
    epoch: u64,
    /// Токен, которого нет в хранилище: при выходе его отзываем.
    unsaved: Option<Arc<StoredToken>>,
    /// Хранилище паролей не ответило или ответило ошибкой.
    no_store: bool,
    rereads: u8,
    reread_at: Option<Instant>,
    /// Токен уже удаляется из хранилища.
    leaving: bool,
    /// Громкость, которую прислала панель: достаётся и новой библиотеке.
    volume: Option<f32>,
    limit: usize,
    jobs: Vec<Job>,
    toasts: Vec<String>,
    sent_screen: Option<Screen>,
    /// Последний отправленный плеер и когда.
    sent_player: Option<(proto::Player, Instant)>,
    sent_view: Option<proto::View>,
    /// Список мог измениться: пересобрать.
    view_dirty: bool,
    closed: bool,
}

/// Разошлась ли позиция `current` с той, что панель насчитала от `sent`.
fn drifted(sent: &proto::Player, since: Duration, current: &proto::Player) -> bool {
    let mut expected = sent.position;
    if sent.state.playing && !sent.state.buffering {
        expected += since.as_secs_f64();
        if let Some(end) = sent.state.track.as_ref().and_then(|track| track.duration) {
            expected = expected.min(end);
        }
    }
    (current.position - expected).abs() > DRIFT
}

/// Экран без отсчёта секунд: по нему видно, изменилось ли что-то кроме него.
fn timeless(screen: &Screen) -> Screen {
    let mut screen = screen.clone();
    match &mut screen {
        Screen::Login(Login::Waiting { expires_in, .. }) => *expires_in = 0,
        Screen::Problem {
            retry_in: Some(seconds),
            ..
        } => *seconds = 0,
        _ => {}
    }
    screen
}

/// Сколько целых секунд (вверх) осталось до `at`.
fn seconds_left(at: Instant, now: Instant) -> u64 {
    let left = at.saturating_duration_since(now);
    left.as_secs() + u64::from(left.subsec_nanos() > 0)
}

/// Код и адрес страницы ввода (без `https://`, как в окне).
fn code_texts(code: &DeviceCode) -> (String, String) {
    let url = &code.verification_url;
    let host = url.host_str().unwrap_or_default();
    (code.user_code.clone(), format!("{host}{}", url.path()))
}

/// Понятный текст ошибки: без сети — тот же, что в окне.
fn explain(failure: &Failure) -> String {
    if failure.kind == FailureKind::Offline {
        gate::OFFLINE_TEXT.to_owned()
    } else {
        sentence(&failure.text)
    }
}

impl<W: Write> Core<W> {
    pub fn new(out: W, http: Option<reqwest::Client>, settings: Settings) -> Self {
        Self {
            out,
            http,
            settings,
            stage: Stage::Starting,
            epoch: 0,
            unsaved: None,
            no_store: false,
            rereads: 0,
            reread_at: None,
            leaving: false,
            volume: None,
            limit: PAGE,
            jobs: Vec::new(),
            toasts: Vec::new(),
            sent_screen: None,
            sent_player: None,
            sent_view: None,
            view_dirty: false,
            closed: false,
        }
    }

    /// Первая строка и чтение токена.
    pub fn start(&mut self, now: Instant) -> io::Result<()> {
        let hello = Outgoing::Hello(proto::Hello {
            protocol: proto::PROTOCOL,
            version: env!("CARGO_PKG_VERSION").to_owned(),
        });
        self.send(&hello)?;
        self.jobs.push(Job::LoadToken(self.epoch));
        self.publish(now)
    }

    pub fn closed(&self) -> bool {
        self.closed
    }

    pub fn take_jobs(&mut self) -> Vec<Job> {
        std::mem::take(&mut self.jobs)
    }

    /// Выход: запись очереди и статистики, звук замолкает. Возвращает токен,
    /// который надо отозвать.
    pub fn shutdown(&mut self) -> Option<Arc<StoredToken>> {
        if let Stage::Main(library) = &mut self.stage {
            library.listen_shutdown();
            library.queue_shutdown();
        }
        self.stage = Stage::Starting;
        self.unsaved.take()
    }

    /// Ближайший срок, когда надо проснуться без событий.
    pub fn deadline(&self) -> Option<Instant> {
        match &self.stage {
            Stage::Login(Step::Waiting { until, .. }) => Some(*until),
            Stage::Login(Step::Idle(_)) => self.reread_at,
            Stage::Problem { retry_at, .. } => *retry_at,
            _ => None,
        }
    }

    /// Наступил ли срок: истёк код, пора повторить или перечитать хранилище.
    pub fn tick(&mut self, now: Instant) {
        if self.deadline().is_none_or(|at| now < at) {
            return;
        }
        match &self.stage {
            Stage::Login(Step::Waiting { .. }) => {
                self.epoch += 1;
                self.stage = Stage::Login(Step::Expired);
            }
            Stage::Login(Step::Idle(_)) => {
                self.reread_at = None;
                self.jobs.push(Job::LoadToken(self.epoch));
            }
            Stage::Problem { token, .. } => {
                let token = token.clone();
                self.check(token);
            }
            _ => {}
        }
    }

    pub fn handle(&mut self, event: Event, now: Instant) {
        if self.closed {
            return;
        }
        // Позиция приходит каждую секунду, а список может быть длинным.
        if !matches!(
            event,
            Event::Library(_, Message::Audio(audio::Event::Progress { .. }))
        ) {
            self.view_dirty = true;
        }
        let epoch = self.epoch;
        match event {
            Event::Command(command) => self.command(command),
            Event::Closed => self.closed = true,
            Event::Stored(from, stored) if from == epoch => self.stored(stored, now),
            Event::Code(from, result) if from == epoch => self.code_received(result, now),
            Event::Token(from, result) if from == epoch => self.token_received(result),
            Event::LoginChecked(from, token, result) if from == epoch => {
                self.login_checked(token, result);
            }
            Event::Saved(from, token, status, saved) if from == epoch => {
                self.token_saved(token, status, saved);
            }
            Event::Checked(from, token, result) if from == epoch => {
                self.status_checked(token, result, now);
            }
            Event::Deleted(from, token, result) if from == epoch => match result {
                Ok(()) => self.logged_out(token),
                Err(failure) => {
                    self.leaving = false;
                    self.toasts
                        .push(format!("Выйти не удалось: {}", failure.text));
                }
            },
            Event::Library(from, message) if from == epoch => self.dispatch(message),
            // Итоги прошлого поколения.
            _ => {}
        }
    }

    // ------------------------------------------------------------ команды

    fn command(&mut self, command: Command) {
        if let Command::Volume { value } = command {
            self.volume = Some(value.clamp(0.0, 1.0) as f32);
        }
        match command {
            Command::Login => self.login(),
            Command::Logout => self.logout(),
            Command::Retry => match &mut self.stage {
                Stage::Problem { token, .. } => {
                    let token = token.clone();
                    self.check(token);
                }
                Stage::Paywall {
                    token,
                    checking,
                    error,
                    ..
                } if !*checking && !self.leaving => {
                    *checking = true;
                    *error = None;
                    let token = token.clone();
                    self.jobs.push(Job::Check(self.epoch, token));
                }
                _ => self.forward_command(&Command::Retry),
            },
            Command::More => self.limit = (self.limit + PAGE).min(PAGE_MAX),
            command => {
                if matches!(
                    command,
                    Command::Section { .. }
                        | Command::Open { .. }
                        | Command::Back
                        | Command::Search { .. }
                ) {
                    self.limit = PAGE;
                }
                self.forward_command(&command);
            }
        }
    }

    fn forward_command(&mut self, command: &Command) {
        let Stage::Main(library) = &self.stage else {
            return;
        };
        let epoch = self.epoch;
        for message in library.deck_messages(command, self.limit) {
            // Вход мог слететь на предыдущем сообщении.
            if self.epoch != epoch {
                break;
            }
            self.dispatch(message);
        }
    }

    /// Сообщение библиотеке и то, что она попросила.
    fn dispatch(&mut self, message: Message) {
        let Stage::Main(library) = &mut self.stage else {
            return;
        };
        let (task, effect) = library.update(message, self.http.as_ref());
        self.jobs.push(Job::Library(self.epoch, task));
        match effect {
            Some(Effect::Toast(text)) => self.toasts.push(text),
            Some(Effect::Relogin) => self.show_login(Some(RELOGIN.to_owned())),
            // Остальное — про окно.
            _ => {}
        }
    }

    // ------------------------------------------------------------ вход

    /// Экран входа без кода; библиотека, если была, выбрасывается.
    fn show_login(&mut self, notice: Option<String>) {
        if matches!(self.stage, Stage::Main(_)) {
            self.epoch += 1;
        }
        self.unsaved = None;
        self.leaving = false;
        self.reread_at = None;
        self.stage = Stage::Login(Step::Idle(notice));
    }

    fn stored(&mut self, stored: Stored, now: Instant) {
        let requested = matches!(self.stage, Stage::Login(Step::Requesting));
        if !matches!(
            self.stage,
            Stage::Starting | Stage::Login(Step::Idle(_) | Step::Requesting)
        ) {
            return;
        }
        match stored {
            Stored::Token(token) => {
                self.no_store = false;
                self.reread_at = None;
                self.check(token);
            }
            // Пользователь уже попросил код: вместо токена — запрос.
            _ if requested => self.jobs.push(Job::RequestCode(self.epoch)),
            Stored::Empty => {
                self.no_store = false;
                self.reread_at = None;
                self.stage = Stage::Login(Step::Idle(None));
            }
            Stored::Failed | Stored::Hung => {
                if matches!(self.stage, Stage::Starting) {
                    self.rereads = if matches!(stored, Stored::Failed) {
                        REREADS
                    } else {
                        0
                    };
                } else {
                    self.rereads = self.rereads.saturating_sub(1);
                    if matches!(stored, Stored::Hung) {
                        self.rereads = 0;
                    }
                }
                self.no_store = true;
                self.reread_at = (self.rereads > 0).then(|| now + REREAD_EVERY);
                self.stage = Stage::Login(Step::Idle(Some(NO_STORE.to_owned())));
            }
        }
    }

    /// Команда `login`: запросить код.
    fn login(&mut self) {
        if !matches!(
            self.stage,
            Stage::Login(Step::Idle(_) | Step::Expired | Step::Failed(_))
        ) {
            return;
        }
        // Новое поколение: прежнее ожидание и чтение уже не нужны.
        self.epoch += 1;
        self.reread_at = None;
        self.stage = Stage::Login(Step::Requesting);
        self.jobs.push(if self.no_store {
            Job::LoadToken(self.epoch)
        } else {
            Job::RequestCode(self.epoch)
        });
    }

    fn code_received(
        &mut self,
        result: Result<(Arc<OAuthApp>, Arc<DeviceCode>), Failure>,
        now: Instant,
    ) {
        if !matches!(self.stage, Stage::Login(Step::Requesting)) {
            return;
        }
        self.stage = Stage::Login(match result {
            Ok((app, code)) => {
                self.jobs.push(Job::Wait(self.epoch, app, code.clone()));
                Step::Waiting {
                    until: now + code.expires_in,
                    code,
                }
            }
            Err(failure) => Step::Failed(explain(&failure)),
        });
    }

    fn token_received(&mut self, result: Result<Arc<StoredToken>, Failure>) {
        let Stage::Login(step) = &mut self.stage else {
            return;
        };
        match result {
            Ok(token) => {
                let code = match step {
                    Step::Waiting { code, .. } => Some(code.clone()),
                    _ => None,
                };
                *step = Step::Finishing(code);
                self.unsaved = Some(token.clone());
                self.jobs.push(Job::LoginCheck(self.epoch, token));
            }
            Err(failure) if failure.kind == FailureKind::CodeExpired => *step = Step::Expired,
            Err(failure) => *step = Step::Failed(explain(&failure)),
        }
    }

    fn login_checked(&mut self, token: Arc<StoredToken>, result: Result<AccountStatus, Failure>) {
        let Stage::Login(step) = &mut self.stage else {
            return;
        };
        match result {
            Err(failure) if failure.kind == FailureKind::Unauthorized => {
                *step = Step::Failed(REJECTED.to_owned());
                self.unsaved = None;
                self.jobs.push(Job::Revoke(token));
            }
            // Не проверилась подписка — проверим после сохранения.
            result => self.jobs.push(Job::Save(self.epoch, token, result.ok())),
        }
    }

    fn token_saved(&mut self, token: Arc<StoredToken>, status: Option<AccountStatus>, saved: bool) {
        if !matches!(self.stage, Stage::Login(_)) {
            return;
        }
        if saved {
            self.unsaved = None;
        }
        match status {
            Some(status) => self.route(token, status),
            None => self.check(token),
        }
    }

    fn check(&mut self, token: Arc<StoredToken>) {
        self.stage = Stage::Checking;
        self.jobs.push(Job::Check(self.epoch, token));
    }

    fn status_checked(
        &mut self,
        token: Arc<StoredToken>,
        result: Result<AccountStatus, Failure>,
        now: Instant,
    ) {
        let on_paywall = match &self.stage {
            Stage::Checking => false,
            Stage::Paywall { checking: true, .. } => true,
            _ => return,
        };
        match result {
            Ok(status) => self.route(token, status),
            Err(failure) if failure.kind == FailureKind::Unauthorized => {
                self.show_login(Some(RELOGIN.to_owned()));
            }
            Err(failure) if on_paywall => {
                if let Stage::Paywall {
                    checking, error, ..
                } = &mut self.stage
                {
                    *checking = false;
                    *error = Some(format!("Проверить не удалось. {}", sentence(&failure.text)));
                }
            }
            // Ошибка запроса — «проверить не удалось», а не «подписка есть».
            Err(failure) => {
                let offline = failure.kind == FailureKind::Offline;
                self.stage = Stage::Problem {
                    token,
                    title: if offline {
                        "Нет подключения к интернету"
                    } else {
                        "Не удалось проверить подписку"
                    },
                    text: explain(&failure),
                    retry_at: offline.then(|| now + OFFLINE_RETRY),
                };
            }
        }
    }

    /// Куда идти после проверки. Библиотека (и плеер) — только с пропуском.
    fn route(&mut self, token: Arc<StoredToken>, status: AccountStatus) {
        let Some(permit) = status.playback_permit() else {
            self.stage = Stage::Paywall {
                token,
                status,
                checking: false,
                error: None,
            };
            self.jobs.push(Job::RemoveQueue);
            return;
        };
        let (mut library, task) = Library::new(
            token,
            status,
            permit,
            HEIGHT,
            self.http.as_ref(),
            &self.settings.plugins,
        );
        library.set_sound(self.settings.quality, self.settings.normalize);
        library.set_equalizer(self.settings.eq.settings);
        library.set_wave_settings(self.settings.wave.clone());
        let events = library.deck_events();
        self.epoch += 1;
        self.limit = PAGE;
        self.stage = Stage::Main(Box::new(library));
        if let Some(events) = events {
            self.jobs.push(Job::Audio(self.epoch, events));
        }
        self.jobs.push(Job::Library(self.epoch, task));
        if let Some(volume) = self.volume {
            self.dispatch(Message::VolumeSet(volume));
        }
    }

    // ------------------------------------------------------------ выход из аккаунта

    fn logout(&mut self) {
        if self.leaving {
            return;
        }
        let token = match &self.stage {
            Stage::Paywall {
                token,
                checking: false,
                ..
            } => token.clone(),
            Stage::Main(library) => library.token(),
            _ => return,
        };
        // Токена в хранилище нет — удалять нечего.
        if self.unsaved.is_some() {
            self.logged_out(token);
        } else {
            self.leaving = true;
            self.jobs.push(Job::Delete(self.epoch, token));
        }
    }

    /// Токена на устройстве больше нет: отзываем и чистим данные аккаунта.
    fn logged_out(&mut self, token: Arc<StoredToken>) {
        self.show_login(None);
        self.jobs.push(Job::Revoke(token));
        self.jobs.push(Job::ForgetHistory);
        self.jobs.push(Job::RemoveQueue);
    }

    // ------------------------------------------------------------ вывод

    fn screen(&self, now: Instant) -> Screen {
        match &self.stage {
            Stage::Starting => Screen::Starting,
            Stage::Checking => Screen::Checking,
            Stage::Login(step) => Screen::Login(match step {
                Step::Idle(notice) => Login::Idle {
                    notice: notice.clone(),
                },
                Step::Requesting | Step::Finishing(None) => Login::Requesting,
                Step::Waiting { code, until } => {
                    let (code, url) = code_texts(code);
                    Login::Waiting {
                        code,
                        url,
                        expires_in: seconds_left(*until, now),
                    }
                }
                Step::Finishing(Some(code)) => {
                    let (code, url) = code_texts(code);
                    Login::Finishing { code, url }
                }
                Step::Expired => Login::Expired,
                Step::Failed(error) => Login::Failed {
                    error: error.clone(),
                },
            }),
            Stage::Paywall {
                status,
                checking,
                error,
                ..
            } => {
                let (title, text, hint) = gate::paywall_texts(status);
                Screen::Paywall {
                    title: title.to_owned(),
                    text,
                    hint: hint.to_owned(),
                    checking: *checking,
                    error: error.clone(),
                }
            }
            Stage::Problem {
                title,
                text,
                retry_at,
                ..
            } => Screen::Problem {
                title: (*title).to_owned(),
                text: text.clone(),
                retry_in: retry_at.map(|at| seconds_left(at, now)),
            },
            Stage::Main(library) => Screen::Main {
                account: library.status().account().name(),
                saved: self.unsaved.is_none(),
            },
        }
    }

    /// Шлёт панели то, что изменилось. Ошибка записи — панель закрылась.
    pub fn publish(&mut self, now: Instant) -> io::Result<()> {
        let screen = self.screen(now);
        let key = timeless(&screen);
        if self.sent_screen.as_ref() != Some(&key) {
            self.send(&Outgoing::Screen(screen))?;
            self.sent_screen = Some(key);
        }
        for text in std::mem::take(&mut self.toasts) {
            self.send(&Outgoing::Toast(proto::Toast { text }))?;
        }
        let Stage::Main(library) = &self.stage else {
            self.sent_player = None;
            self.sent_view = None;
            return Ok(());
        };
        let player = library.deck_player();
        let view =
            (self.view_dirty || self.sent_view.is_none()).then(|| library.deck_view(self.limit));
        self.view_dirty = false;
        let changed = self.sent_player.as_ref().is_none_or(|(sent, at)| {
            sent.state != player.state || drifted(sent, now.saturating_duration_since(*at), &player)
        });
        if changed {
            self.send(&Outgoing::Player(player.clone()))?;
            self.sent_player = Some((player, now));
        }
        if let Some(view) = view
            && self.sent_view.as_ref() != Some(&view)
        {
            let message = Outgoing::View(view);
            self.send(&message)?;
            if let Outgoing::View(view) = message {
                self.sent_view = Some(view);
            }
        }
        Ok(())
    }

    /// Одна строка — один объект.
    fn send(&mut self, message: &Outgoing) -> io::Result<()> {
        let mut line = serde_json::to_vec(message).map_err(io::Error::other)?;
        line.push(b'\n');
        self.out.write_all(&line)?;
        self.out.flush()
    }
}

#[cfg(test)]
mod tests;
