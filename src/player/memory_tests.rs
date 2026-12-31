//! Плеер и его фоновый рантайм: задачи выполняются, а при удалении плеера
//! всё останавливается. Сети и слышимого звука нет: только 127.0.0.1 и
//! несуществующий файл.

use std::io::Read as _;
use std::net::TcpListener;
use std::sync::Arc;
use std::time::Duration;

use iced::futures::StreamExt as _;

use super::*;
use crate::api;
use crate::storage::token::StoredToken;

const WAIT: Duration = Duration::from_secs(10);

fn player() -> Player {
    let permit = api::sample_plus_status().playback_permit().unwrap();
    let token = Arc::new(StoredToken {
        access_token: "test".to_owned(),
        refresh_token: None,
        expires_at: None,
    });
    Player::new(&permit, reqwest::Client::new(), token).unwrap()
}

/// Ждёт первое событие, подходящее под `pick`; `None` — поток закрылся.
fn wait(events: Events, pick: impl Fn(&Event) -> bool) -> Option<Event> {
    let runtime = tokio::runtime::Builder::new_current_thread()
        .enable_all()
        .build()
        .unwrap();
    runtime.block_on(async {
        let mut stream = Box::pin(events.stream());
        tokio::time::timeout(WAIT, async {
            while let Some(event) = stream.next().await {
                if pick(&event) {
                    return Some(event);
                }
            }
            None
        })
        .await
        .expect("событие не пришло за отведённое время")
    })
}

// Уронит: поток плеера не завершается при удалении (канал событий не
// закрывается, рантайм и память остаются).
#[test]
fn dropping_the_player_closes_its_events() {
    let player = player();
    let events = player.events();
    drop(player);
    assert!(wait(events, |_| false).is_none());
}

// Уронит: блокирующие задачи рантайма не выполняются — трек с диска молча
// висит без ошибки.
#[test]
fn missing_file_is_reported() {
    let player = player();
    let events = player.events();
    let path = std::env::temp_dir().join("plastinka-нет-такого-каталога/нет такого.mp3");
    player.send(Command::Play {
        id: 1,
        sound: Sound::File(path),
        start: Duration::ZERO,
        norm: 1.0,
    });
    assert!(wait(events, |event| matches!(event, Event::Failed { .. })).is_some());
}

// Уронит: асинхронная загрузка не идёт (рантайм без своего потока или без
// драйвера сети) либо продолжается после удаления плеера.
#[test]
fn stream_download_runs_and_stops_with_the_player() {
    let listener = TcpListener::bind("127.0.0.1:0").unwrap();
    let port = listener.local_addr().unwrap().port();
    let (sender, receiver) = std::sync::mpsc::channel();
    std::thread::spawn(move || {
        if let Ok((socket, _)) = listener.accept() {
            let _ = sender.send(socket);
        }
    });
    let player = player();
    player.send(Command::Play {
        id: 1,
        sound: Sound::Url(format!("https://127.0.0.1:{port}/track")),
        start: Duration::ZERO,
        norm: 1.0,
    });
    let mut socket = receiver
        .recv_timeout(WAIT)
        .expect("загрузка не обратилась к серверу");
    drop(player);
    socket.set_read_timeout(Some(WAIT)).unwrap();
    // Сервер молчит: соединение может закрыть только клиент.
    let mut buffer = [0; 4096];
    let closed = loop {
        match socket.read(&mut buffer) {
            Ok(0) => break true,
            Ok(_) => {}
            Err(err) => {
                break !matches!(
                    err.kind(),
                    std::io::ErrorKind::TimedOut | std::io::ErrorKind::WouldBlock
                );
            }
        }
    };
    assert!(closed, "соединение живо после удаления плеера");
}
