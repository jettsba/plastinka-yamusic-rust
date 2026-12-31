//! Разовая отдача памяти после запуска (`trim::startup_due`): один раз за
//! запуск, когда главный экран на виду. Окно не открывается.

use std::sync::Arc;

use super::*;
use crate::api::{self, Track};
use crate::storage::token::StoredToken;
use crate::tray;
use crate::ui::{App, Message as AppMessage, Screen, trim};

fn track(id: &str) -> Track {
    Track {
        id: id.to_owned(),
        title: None,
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

/// Приложение на главном экране, играет второй трек из трёх.
fn playing_app() -> App {
    let status = api::sample_plus_status();
    let permit = status.playback_permit().unwrap();
    let token = Arc::new(StoredToken {
        access_token: "test".to_owned(),
        refresh_token: None,
        expires_at: None,
    });
    let mut library = Library::new(
        token,
        status,
        permit,
        800.0,
        None,
        &PluginSettings::default(),
    )
    .0;
    let list = vec![track("1"), track("2"), track("3")];
    library.queue = Some(Queue::new(ListKey::Liked, Arc::new(list), 1));
    library.player.playing = true;
    library.player.loaded = true;
    library.player.position = 42.0;
    let mut app = App::boot().0;
    app.prefs.discord.enabled = false;
    app.media_failed = true;
    app.screen = Screen::Main(Box::new(library));
    app
}

/// Очередь, место в ней, игра и позиция.
fn playback(app: &App) -> (Vec<String>, usize, bool, f32) {
    let Screen::Main(library) = &app.screen else {
        panic!("не главный экран");
    };
    let queue = library.queue.as_ref().expect("очередь пропала");
    (
        queue.tracks.iter().map(|track| track.id.clone()).collect(),
        queue.current,
        library.player.playing,
        library.player.position,
    )
}

#[test]
fn startup_due_only_on_visible_main_screen_once() {
    for bits in 0..8_u8 {
        let flag = |bit: u8| bits & (1 << bit) != 0;
        let (main, paused, done) = (flag(0), flag(1), flag(2));
        assert_eq!(
            trim::startup_due(main, paused, done),
            main && !paused && !done,
            "{main} {paused} {done}"
        );
    }
}

#[test]
fn startup_trim_happens_once_per_run() {
    let mut app = playing_app();
    let before = playback(&app);
    assert!(app.startup_trim_due());
    let _ = app.update(AppMessage::TrimStartup);
    assert!(app.startup_trimmed && !app.startup_trim_due());
    // Ни показ окна, ни возврат из трея второй раз его не взводят.
    for _ in 0..2 {
        let _ = app.update(AppMessage::Minimized(Some(true)));
        let _ = app.update(AppMessage::Minimized(Some(false)));
        let _ = app.update(AppMessage::Tray(tray::Action::Toggle));
        let _ = app.update(AppMessage::Tray(tray::Action::Toggle));
        assert!(!app.startup_trim_due());
    }
    assert_eq!(playback(&app), before);
}

#[test]
fn startup_trim_waits_for_the_main_screen() {
    let mut app = playing_app();
    for screen in [Screen::Starting, Screen::Checking] {
        app.screen = screen;
        assert!(!app.startup_trim_due());
        let _ = app.update(AppMessage::TrimStartup);
        assert!(!app.startup_trimmed);
    }
}

#[test]
fn hidden_start_is_trimmed_after_the_first_show() {
    let mut app = playing_app();
    app.hidden = true;
    assert!(!app.startup_trim_due());
    // Сообщение, которое пришло уже после скрытия окна, ничего не делает.
    let _ = app.update(AppMessage::TrimStartup);
    assert!(!app.startup_trimmed);
    let _ = app.update(AppMessage::Tray(tray::Action::Toggle));
    assert!(!app.hidden && app.startup_trim_due());
}

#[test]
fn startup_trim_does_not_replace_the_minimized_one() {
    let mut app = playing_app();
    let _ = app.update(AppMessage::TrimStartup);
    assert!(app.startup_trimmed && !app.trimmed);
    let _ = app.update(AppMessage::Minimized(Some(true)));
    assert!(app.trim_due());
    let _ = app.update(AppMessage::TrimMemory);
    assert!(app.trimmed);
}
