//! Запуск и остановка фоновой задачи Discord. Статус выключен (настройки не
//! присылаются), поэтому к Discord никто не подключается.

use std::time::Instant;

use super::*;

// Уронит: задача не выполняется (рантайм без своего потока) или не замечает
// закрытия канала — тогда выход ждёт весь срок `SHUTDOWN`.
#[test]
fn drop_finishes_the_idle_task_without_waiting_out_the_timeout() {
    let rpc = Rpc::start("123456789").unwrap();
    // Даём задаче встать на ожидание настроек.
    std::thread::sleep(Duration::from_millis(50));
    let started = Instant::now();
    drop(rpc);
    let spent = started.elapsed();
    assert!(spent < SHUTDOWN - Duration::from_millis(50), "{spent:?}");
}

// Уронит: пустой Application ID заводит поток и рантайм впустую.
#[test]
fn empty_app_id_starts_nothing() {
    // Отладочный хук вывода в stderr запускает задачу и без ID.
    if std::env::var_os("PLASTINKA_TEST_DISCORD").is_none() {
        assert!(Rpc::start("").is_none());
    }
}

// Уронит: пауза перед переподключением не замечает закрытия канала — тогда при
// выходе без запущенного Discord задача не завершается сама.
#[tokio::test]
async fn reconnect_pause_ends_when_the_channel_closes() {
    let (tx, mut rx) = watch::channel(State::default());
    assert!(!wait_or_closed(&mut rx, Duration::from_millis(20)).await);
    drop(tx);
    let closed = tokio::time::timeout(
        Duration::from_secs(5),
        wait_or_closed(&mut rx, Duration::from_secs(60)),
    )
    .await;
    assert_eq!(closed.ok(), Some(true));
}
