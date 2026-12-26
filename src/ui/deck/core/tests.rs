use serde_json::Value;

use super::super::proto::{Player, PlayerState, Repeat, Section, Track};
use super::*;
use crate::ui::queue::ListKey;

fn token() -> Arc<StoredToken> {
    Arc::new(StoredToken {
        access_token: "test".to_owned(),
        refresh_token: None,
        expires_at: None,
    })
}

fn failure(kind: FailureKind) -> Failure {
    Failure {
        kind,
        text: "сбой".to_owned(),
    }
}

fn track(id: &str) -> api::Track {
    api::Track {
        id: id.to_owned(),
        title: Some(format!("Трек {id}")),
        version: None,
        artists: Vec::new(),
        album_id: None,
        album_title: None,
        duration: None,
        available: true,
        cover_uri: None,
        warning: api::Warning::None,
        loudness: None,
        lyrics: None,
    }
}

struct Deck {
    core: Core<Vec<u8>>,
    now: Instant,
}

impl Deck {
    fn new() -> Self {
        let now = Instant::now();
        let mut core = Core::new(Vec::new(), None, Settings::default());
        core.start(now).unwrap();
        Self { core, now }
    }

    fn send(&mut self, event: Event) {
        self.core.handle(event, self.now);
        self.core.publish(self.now).unwrap();
    }

    fn command(&mut self, command: Command) {
        self.send(Event::Command(command));
    }

    /// Строки, отправленные с прошлого вызова.
    fn lines(&mut self) -> Vec<Value> {
        std::mem::take(&mut self.core.out)
            .split(|byte| *byte == b'\n')
            .filter(|line| !line.is_empty())
            .map(|line| serde_json::from_slice(line).unwrap())
            .collect()
    }

    fn of(lines: &[Value], kind: &str) -> Vec<Value> {
        lines
            .iter()
            .filter(|line| line["type"] == kind)
            .cloned()
            .collect()
    }

    fn screen(&mut self) -> Value {
        Self::of(&self.lines(), "screen").pop().unwrap()
    }

    /// Токен из хранилища и удачная проверка с Плюсом.
    fn main() -> Self {
        let mut deck = Self::new();
        deck.send(Event::Stored(0, Stored::Token(token())));
        deck.send(Event::Checked(0, token(), Ok(api::sample_plus_status())));
        deck.core.take_jobs();
        deck
    }

    fn library(&mut self, message: Message) {
        let epoch = self.core.epoch;
        self.send(Event::Library(epoch, message));
    }

    fn liked(&mut self, count: u32) {
        let tracks = (0..count).map(|id| track(&id.to_string())).collect();
        self.command(Command::Section {
            name: Section::Liked,
        });
        self.library(Message::LikesLoaded(Ok(Arc::new(tracks))));
    }
}

#[test]
fn hello_goes_first_and_screen_is_not_repeated() {
    let mut deck = Deck::new();
    let lines = deck.lines();
    assert_eq!(lines[0]["type"], "hello");
    assert_eq!(lines[1]["name"], "starting");
    assert_eq!(lines.len(), 2);
    deck.core.publish(deck.now).unwrap();
    deck.command(Command::Toggle);
    assert!(deck.lines().is_empty());
}

#[test]
fn an_unavailable_store_gives_idle_with_notice_and_is_read_again() {
    let mut deck = Deck::new();
    deck.core.take_jobs();
    deck.send(Event::Stored(0, Stored::Failed));
    let screen = deck.screen();
    assert_eq!(screen["step"], "idle");
    assert_eq!(screen["notice"], NO_STORE);
    assert_eq!(deck.core.deadline(), Some(deck.now + REREAD_EVERY));
    deck.core.tick(deck.now);
    assert!(deck.core.take_jobs().is_empty());
    // Двенадцать повторов и всё.
    for _ in 0..REREADS {
        deck.now += REREAD_EVERY;
        deck.core.tick(deck.now);
        assert!(matches!(
            deck.core.take_jobs().as_slice(),
            [Job::LoadToken(0)]
        ));
        deck.send(Event::Stored(0, Stored::Failed));
    }
    assert_eq!(deck.core.deadline(), None);
    // Хранилище ожило и пусто: предупреждение убирается.
    deck.send(Event::Stored(0, Stored::Empty));
    assert!(deck.screen().get("notice").is_none());
}

#[test]
fn a_hung_store_is_not_read_again_but_login_tries_once() {
    let mut deck = Deck::new();
    deck.send(Event::Stored(0, Stored::Hung));
    assert_eq!(deck.core.deadline(), None);
    deck.core.take_jobs();
    deck.command(Command::Login);
    assert!(matches!(
        deck.core.take_jobs().as_slice(),
        [Job::LoadToken(1)]
    ));
    deck.send(Event::Stored(1, Stored::Failed));
    assert!(matches!(
        deck.core.take_jobs().as_slice(),
        [Job::RequestCode(1)]
    ));
    assert_eq!(deck.screen()["step"], "requesting");
    deck.send(Event::Code(1, Err(failure(FailureKind::Offline))));
    let screen = deck.screen();
    assert_eq!(screen["step"], "failed");
    assert_eq!(screen["error"], gate::OFFLINE_TEXT);
    assert_eq!(deck.core.deadline(), None);
}

#[test]
fn a_failed_save_opens_main_without_saving() {
    let mut deck = Deck::new();
    deck.send(Event::Stored(0, Stored::Empty));
    deck.command(Command::Login);
    deck.core.stage = Stage::Login(Step::Finishing(None));
    deck.core.unsaved = Some(token());
    deck.send(Event::Saved(
        1,
        token(),
        Some(api::sample_plus_status()),
        false,
    ));
    let screen = Deck::of(&deck.lines(), "screen").pop().unwrap();
    assert_eq!(screen["name"], "main");
    assert_eq!(screen["saved"], false);
    // Выход с несохранённым токеном не трогает хранилище.
    deck.core.take_jobs();
    deck.command(Command::Logout);
    let jobs = deck.core.take_jobs();
    assert!(jobs.iter().any(|job| matches!(job, Job::Revoke(_))));
    assert!(!jobs.iter().any(|job| matches!(job, Job::Delete(..))));
    assert_eq!(deck.screen()["step"], "idle");
}

#[test]
fn login_on_main_does_nothing_and_logout_deletes_first() {
    let mut deck = Deck::main();
    deck.lines();
    deck.command(Command::Login);
    assert!(deck.core.take_jobs().is_empty());
    assert!(deck.lines().is_empty());
    deck.command(Command::Logout);
    let epoch = deck.core.epoch;
    assert!(matches!(
        deck.core.take_jobs().as_slice(),
        [Job::Delete(from, _)] if *from == epoch
    ));
    deck.send(Event::Deleted(
        epoch,
        token(),
        Err(failure(FailureKind::Keyring)),
    ));
    let lines = deck.lines();
    assert_eq!(
        Deck::of(&lines, "toast")[0]["text"],
        "Выйти не удалось: сбой"
    );
    assert!(matches!(deck.core.stage, Stage::Main(_)));
    deck.command(Command::Logout);
    deck.send(Event::Deleted(epoch, token(), Ok(())));
    assert_eq!(deck.screen()["name"], "login");
}

#[test]
fn without_plus_there_is_no_library() {
    let mut deck = Deck::new();
    deck.send(Event::Stored(0, Stored::Token(token())));
    deck.core.take_jobs();
    deck.send(Event::Checked(0, token(), Ok(api::sample_no_plus_status())));
    assert!(matches!(deck.core.stage, Stage::Paywall { .. }));
    assert!(matches!(
        deck.core.take_jobs().as_slice(),
        [Job::RemoveQueue]
    ));
    let lines = deck.lines();
    assert_eq!(Deck::of(&lines, "screen").pop().unwrap()["name"], "paywall");
    assert!(Deck::of(&lines, "player").is_empty());
    deck.command(Command::Retry);
    assert_eq!(deck.screen()["checking"], true);
    deck.send(Event::Checked(0, token(), Err(failure(FailureKind::Other))));
    let screen = deck.screen();
    assert_eq!(screen["checking"], false);
    assert_eq!(screen["error"], "Проверить не удалось. Сбой.");
}

#[test]
fn a_failed_check_is_a_problem_not_main() {
    let mut deck = Deck::new();
    deck.send(Event::Stored(0, Stored::Token(token())));
    deck.send(Event::Checked(
        0,
        token(),
        Err(failure(FailureKind::Offline)),
    ));
    assert!(matches!(deck.core.stage, Stage::Problem { .. }));
    let screen = deck.screen();
    assert_eq!(screen["name"], "problem");
    assert_eq!(screen["retry_in"], 10);
    // Отсчёт секунд сам по себе экран не повторяет.
    deck.now += Duration::from_secs(3);
    deck.core.publish(deck.now).unwrap();
    assert!(deck.lines().is_empty());
    deck.core.take_jobs();
    deck.now += OFFLINE_RETRY;
    deck.core.tick(deck.now);
    assert!(matches!(
        deck.core.take_jobs().as_slice(),
        [Job::Check(0, _)]
    ));
    deck.send(Event::Checked(
        0,
        token(),
        Err(failure(FailureKind::Unauthorized)),
    ));
    assert_eq!(deck.screen()["notice"], RELOGIN);
}

#[test]
fn messages_of_an_old_generation_are_skipped() {
    let mut deck = Deck::main();
    deck.lines();
    let old = deck.core.epoch - 1;
    deck.send(Event::Library(
        old,
        Message::Nav(crate::ui::library::Section::Liked),
    ));
    deck.send(Event::Checked(
        old,
        token(),
        Err(failure(FailureKind::Unauthorized)),
    ));
    assert!(deck.lines().is_empty());
    assert!(matches!(deck.core.stage, Stage::Main(_)));
}

#[test]
fn volume_sent_before_login_reaches_the_library() {
    let mut deck = Deck::new();
    deck.command(Command::Volume { value: 0.25 });
    deck.send(Event::Stored(0, Stored::Token(token())));
    deck.send(Event::Checked(0, token(), Ok(api::sample_plus_status())));
    let lines = deck.lines();
    assert_eq!(Deck::of(&lines, "player").pop().unwrap()["volume"], 0.25);
}

#[test]
fn position_is_sent_again_only_after_a_jump() {
    let mut deck = Deck::main();
    deck.liked(3);
    deck.library(Message::PlayFrom(ListKey::Liked, 0));
    deck.lines();
    deck.now += Duration::from_secs(5);
    deck.core.publish(deck.now).unwrap();
    assert!(deck.lines().is_empty());
    deck.command(Command::Seek { position: 30.0 });
    let players = Deck::of(&deck.lines(), "player");
    assert_eq!(players.last().unwrap()["position"], 30.0);
}

#[test]
fn panel_time_is_the_expected_position() {
    let player = |position, playing| Player {
        position,
        state: PlayerState {
            track: Some(Track {
                id: "1".to_owned(),
                title: String::new(),
                artists: String::new(),
                cover: None,
                duration: Some(100.0),
                explicit: false,
            }),
            playing,
            buffering: false,
            volume: 1.0,
            liked: false,
            shuffle: false,
            repeat: Repeat::Off,
            wave: false,
            source: None,
        },
    };
    let ten = Duration::from_secs(10);
    assert!(!drifted(&player(5.0, true), ten, &player(15.4, true)));
    assert!(drifted(&player(5.0, true), ten, &player(5.0, true)));
    assert!(!drifted(&player(5.0, false), ten, &player(5.0, false)));
    assert!(!drifted(&player(95.0, true), ten, &player(100.0, true)));
}

#[test]
fn more_stops_at_500_and_resets_on_navigation() {
    let mut deck = Deck::main();
    deck.liked(600);
    deck.lines();
    deck.command(Command::More);
    let view = Deck::of(&deck.lines(), "view").pop().unwrap();
    assert_eq!(view["groups"][0]["tracks"].as_array().unwrap().len(), 100);
    for _ in 0..20 {
        deck.command(Command::More);
    }
    assert_eq!(deck.core.limit, PAGE_MAX);
    let view = Deck::of(&deck.lines(), "view").pop().unwrap();
    assert_eq!(view["groups"][0]["tracks"].as_array().unwrap().len(), 500);
    deck.command(Command::Section {
        name: Section::Liked,
    });
    assert_eq!(deck.core.limit, PAGE);
}
