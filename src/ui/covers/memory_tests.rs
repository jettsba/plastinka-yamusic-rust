//! Кэш обложек: то, чего нет в тестах `covers.rs`, — свежесть при повторном
//! показе, очередь загрузок, неудачи и большие обложки.

use super::*;

fn uri(n: u32) -> String {
    format!("avatars.yandex.net/get-music/{n}/%%")
}

fn show(covers: &mut Covers, ns: &[u32], http: Option<&reqwest::Client>) -> Task<Message> {
    let uris: Vec<String> = ns.iter().map(|n| uri(*n)).collect();
    covers.show(uris.iter().map(|uri| (Grade::Small, uri.as_str())), http)
}

fn finish(covers: &mut Covers, n: u32, bytes: Option<Vec<u8>>) -> Task<Message> {
    covers.finished((Grade::Small, uri(n)), bytes, None)
}

fn ready(covers: &Covers, n: u32) -> bool {
    matches!(covers.art(Some(&uri(n))), Art::Ready(..))
}

fn big() -> Arc<Big> {
    let mut png = Vec::new();
    ::image::RgbaImage::from_pixel(32, 32, ::image::Rgba([200, 30, 60, 255]))
        .write_to(
            &mut std::io::Cursor::new(&mut png),
            ::image::ImageFormat::Png,
        )
        .unwrap();
    Arc::new(prepare_big(png).unwrap())
}

// Уронит: вытеснение по порядку загрузки, а не по последнему показу.
#[test]
fn showing_a_cover_again_makes_it_fresh() {
    let mut covers = Covers::with_limit(None, 250);
    for n in [1, 2] {
        let _ = show(&mut covers, &[n], None);
        let _ = finish(&mut covers, n, Some(vec![0; 100]));
    }
    let _ = show(&mut covers, &[1], None);
    let _ = show(&mut covers, &[3], None);
    let _ = finish(&mut covers, 3, Some(vec![0; 100]));
    assert!(ready(&covers, 1) && ready(&covers, 3));
    assert!(!ready(&covers, 2));
}

// Уронит: все обложки грузятся разом (всплеск памяти) или очередь после
// первых шести не продолжается.
#[test]
fn downloads_go_six_at_a_time() {
    let http = reqwest::Client::new();
    let mut covers = Covers::new(None);
    let ns: Vec<u32> = (1..=10).collect();
    assert_eq!(show(&mut covers, &ns, Some(&http)).units(), 6);
    // Повторный показ тех же обложек не запускает их второй раз.
    assert_eq!(show(&mut covers, &ns, Some(&http)).units(), 0);
    let next = covers.finished((Grade::Small, uri(1)), Some(vec![0; 10]), Some(&http));
    assert_eq!(next.units(), 1);
}

// Уронит: неудачная обложка крутится вечным «грузится» или просится заново на
// каждом показе.
#[test]
fn failed_cover_stays_missing_and_is_not_requested_again() {
    let http = reqwest::Client::new();
    let mut covers = Covers::new(None);
    assert_eq!(show(&mut covers, &[1], Some(&http)).units(), 1);
    let _ = finish(&mut covers, 1, None);
    assert!(matches!(covers.art(Some(&uri(1))), Art::Missing));
    assert_eq!(show(&mut covers, &[1], Some(&http)).units(), 0);
}

// Уронит: при смене трека пропадает фон предыдущего или текущего, копятся все
// большие обложки, повторный запрос выкидывает уже загруженную.
#[test]
fn big_covers_keep_current_and_previous() {
    let http = reqwest::Client::new();
    let mut covers = Covers::new(None);
    for n in 1..=3 {
        assert_eq!(covers.want_big(Some(&uri(n)), Some(&http)).units(), 1);
        assert!(covers.big_pending(Some(&uri(n))));
        covers.big_finished(uri(n), Some(big()));
        assert!(!covers.big_pending(Some(&uri(n))));
    }
    let now = Instant::now();
    assert!(covers.big(Some(&uri(1)), now).is_none());
    for n in [2, 3] {
        assert!(covers.big(Some(&uri(n)), now).is_some());
        assert!(covers.dominant(Some(&uri(n))).is_some());
        assert_eq!(covers.want_big(Some(&uri(n)), Some(&http)).units(), 0);
    }
    assert!(covers.big(Some(&uri(2)), now).is_some());
}

// Уронит: поздний отказ стирает уже показанную большую обложку, а ответ на
// вытесненный запрос возвращает её в память.
#[test]
fn late_answers_do_not_disturb_big_covers() {
    let http = reqwest::Client::new();
    let mut covers = Covers::new(None);
    let _ = covers.want_big(Some(&uri(1)), Some(&http));
    covers.big_finished(uri(1), Some(big()));
    covers.big_finished(uri(1), None);
    assert!(covers.big(Some(&uri(1)), Instant::now()).is_some());
    for n in [2, 3] {
        let _ = covers.want_big(Some(&uri(n)), Some(&http));
    }
    covers.big_finished(uri(1), Some(big()));
    assert!(covers.big(Some(&uri(1)), Instant::now()).is_none());
}
