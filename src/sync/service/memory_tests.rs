//! Завершение службы «Слушать вместе»: порт освобождается, поток событий
//! закрывается, собеседник узнаёт о выходе. Только 127.0.0.1, без mDNS.

use std::net::TcpListener as StdListener;
use std::pin::Pin;

use iced::futures::StreamExt;
use keyring_core::CredentialStore;

use super::*;

const WAIT: Duration = Duration::from_secs(8);

struct Peer {
    service: Service,
    events: Pin<Box<dyn Stream<Item = Event>>>,
    addr: SocketAddr,
}

async fn start(id: char) -> Peer {
    let mut config = ServiceConfig::new(id.to_string().repeat(32), id.to_string(), Vec::new());
    config.bind = IpAddr::V4(Ipv4Addr::LOCALHOST);
    config.port = 0;
    config.mdns = false;
    let raw: Arc<CredentialStore> = keyring_core::mock::Store::new().unwrap();
    let store = SecretStore::with_store(raw, "plastinka-sync-memory-test");
    let service = Service::start(42, config, store).unwrap();
    let mut events: Pin<Box<dyn Stream<Item = Event>>> = Box::pin(service.events().stream());
    let addr = next(&mut events, |event| match event {
        Event::Addresses(list) => list.first().cloned(),
        _ => None,
    })
    .await
    .parse()
    .unwrap();
    Peer {
        service,
        events,
        addr,
    }
}

async fn next<T>(
    events: &mut Pin<Box<dyn Stream<Item = Event>>>,
    pick: impl Fn(&Event) -> Option<T>,
) -> T {
    tokio::time::timeout(WAIT, async {
        while let Some(event) = events.next().await {
            if let Some(value) = pick(&event) {
                return value;
            }
        }
        panic!("поток событий закрылся");
    })
    .await
    .expect("событие не пришло")
}

// Уронит: после удаления службы её поток или задачи живы — порт занят, поток
// событий не кончается.
#[tokio::test]
async fn drop_frees_the_port_and_ends_events() {
    let Peer {
        service,
        mut events,
        addr,
    } = start('a').await;
    assert!(StdListener::bind(addr).is_err(), "порт должен быть занят");
    drop(service);
    tokio::time::timeout(WAIT, async { while events.next().await.is_some() {} })
        .await
        .expect("поток событий не закрылся");
    tokio::time::timeout(WAIT, async {
        while StdListener::bind(addr).is_err() {
            tokio::time::sleep(Duration::from_millis(10)).await;
        }
    })
    .await
    .expect("порт не освободился");
}

// Уронит: при выходе из программы прощание не успевает уйти — собеседник
// считает это обрывом и пытается восстановить связь.
#[tokio::test]
async fn drop_says_goodbye_to_the_linked_peer() {
    let mut a = start('a').await;
    let mut b = start('b').await;
    a.service.send(Command::ConnectAddr(b.addr));
    for peer in [&mut a, &mut b] {
        next(&mut peer.events, |event| {
            matches!(event, Event::Pairing { .. }).then_some(())
        })
        .await;
    }
    a.service.send(Command::Decide(true));
    b.service.send(Command::Decide(true));
    for peer in [&mut a, &mut b] {
        next(&mut peer.events, |event| {
            matches!(event, Event::Linked(_)).then_some(())
        })
        .await;
    }
    drop(b.service);
    let lost = next(&mut a.events, |event| match event {
        Event::Disconnected { lost, .. } => Some(*lost),
        _ => None,
    })
    .await;
    assert!(!lost);
}
