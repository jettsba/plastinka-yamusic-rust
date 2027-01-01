//! Когда программа отдаёт системе память (`trim`): только пока окна не на виду
//! и один раз до следующего показа. Окно не открывается.

use std::sync::Arc;

use iced::window;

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
pub(super) fn playing_app() -> App {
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
fn due_only_when_paused_without_mini_once_after_loading() {
    for bits in 0..16_u8 {
        let flag = |bit: u8| bits & (1 << bit) != 0;
        let (paused, mini, trimmed, loading) = (flag(0), flag(1), flag(2), flag(3));
        assert_eq!(
            trim::due(paused, mini, trimmed, loading),
            paused && !mini && !trimmed && !loading,
            "{paused} {mini} {trimmed} {loading}"
        );
    }
}

#[test]
fn visible_window_is_never_trimmed() {
    let mut app = playing_app();
    assert!(!app.trim_due());
    let task = app.update(AppMessage::TrimMemory);
    assert_eq!(task.units(), 0);
    assert!(!app.trimmed);
}

#[test]
fn trims_once_until_window_is_shown_again() {
    let mut app = playing_app();
    let before = playback(&app);
    let _ = app.update(AppMessage::Minimized(Some(true)));
    assert!(app.trim_due());
    let _ = app.update(AppMessage::TrimMemory);
    assert!(app.trimmed && !app.trim_due());
    // Повторное «свёрнуто» без показа ничего не взводит.
    let _ = app.update(AppMessage::Minimized(Some(true)));
    assert!(!app.trim_due());

    let _ = app.update(AppMessage::Minimized(Some(false)));
    assert!(!app.trimmed && !app.trim_due());
    let _ = app.update(AppMessage::Minimized(Some(true)));
    assert!(app.trim_due());
    assert_eq!(playback(&app), before);
}

#[test]
fn tray_is_trimmed_and_show_rearms() {
    let mut app = playing_app();
    let before = playback(&app);
    for _ in 0..2 {
        let _ = app.update(AppMessage::Tray(tray::Action::Toggle));
        assert!(app.trim_due());
        let _ = app.update(AppMessage::TrimMemory);
        assert!(app.trimmed);
        let _ = app.update(AppMessage::Tray(tray::Action::Toggle));
        assert!(!app.trimmed);
    }
    assert_eq!(playback(&app), before);
}

#[test]
fn open_mini_player_blocks_trim() {
    let mut app = playing_app();
    let _ = app.hide_window();
    let mini = window::Id::unique();
    app.mini = Some(mini);
    assert!(!app.trim_due());
    let _ = app.update(AppMessage::TrimMemory);
    assert!(!app.trimmed);
    // Мини-плеер закрыли, главное окно всё ещё спрятано.
    let _ = app.update(AppMessage::CloseRequested(mini));
    assert!(app.hidden && app.trim_due());
}

#[test]
fn no_trim_while_starting_or_checking() {
    let mut app = playing_app();
    app.hidden = true;
    for screen in [Screen::Starting, Screen::Checking] {
        app.screen = screen;
        assert!(!app.trim_due());
        let _ = app.update(AppMessage::TrimMemory);
        assert!(!app.trimmed);
    }
}

#[test]
fn release_can_be_called_repeatedly() {
    for _ in 0..3 {
        trim::release();
    }
}
