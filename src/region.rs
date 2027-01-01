//! Музыка, которую Яндекс прячет по региону аккаунта.
//!
//! Каталог с токеном показывает то, что разрешено в регионе аккаунта, а без
//! токена — то, что разрешено по IP-адресу. Если аккаунт из одной страны, а
//! человек в другой, часть альбомов в поиске пропадает, хотя звук многих из
//! них Яндекс отдаёт. Поэтому тот же запрос шлём ещё раз как гость и
//! добавляем то, чего не хватает.
//!
//! Отдадут ли звук, каталог не говорит: у гостя всё `available: true`.
//! Поэтому добавленный трек недоступен, пока звук не дали с аккаунтом.
//! Первые проверяем здесь, остальные — `crate::relink`, когда их видно.
//!
//! Гостевой запрос только помогает: его ошибка или долгий ответ обычному
//! результату не мешают.

use std::collections::HashSet;
use std::future::Future;
use std::sync::Arc;
use std::time::Duration;

use crate::api::{
    self, Album, AlbumCard, ApiError, Artist, ArtistCard, Best, Found, GUEST, Page, SearchKind,
    SearchResult, Track,
};
use crate::relink;

/// Сколько всего ждать гостевой ответ.
const GUEST_WAIT: Duration = Duration::from_secs(3);
/// Сколько добавленных треков проверяем до показа, сколько сразу и как долго.
const CHECK_TRACKS: usize = 24;
const CHECK_PARALLEL: usize = 8;
const CHECK_WAIT: Duration = Duration::from_secs(2);

/// Обычный запрос и гостевой одновременно. `None` — гостевой не удался.
async fn both<T>(
    main: impl Future<Output = Result<T, ApiError>>,
    guest: impl Future<Output = Result<T, ApiError>>,
) -> (Result<T, ApiError>, Option<T>) {
    let guest = async {
        // С тестовым токеном ответы готовые, в сеть не ходим.
        if crate::storage::test_hooks_active() {
            return None;
        }
        tokio::time::timeout(GUEST_WAIT, guest).await.ok()?.ok()
    };
    tokio::join!(main, guest)
}

/// Треки гостя недоступны, пока звук не проверен.
fn unchecked(mut tracks: Vec<Track>) -> Vec<Track> {
    for track in &mut tracks {
        track.available = false;
    }
    tracks
}

/// Какие из `ids` Яндекс играет с этим аккаунтом. Не успели — не играют.
async fn playing(http: &reqwest::Client, token: &str, ids: Vec<String>) -> HashSet<String> {
    let mut open = HashSet::new();
    let mut ids = ids.into_iter().take(CHECK_TRACKS);
    let mut checks = tokio::task::JoinSet::new();
    let run = async {
        loop {
            while checks.len() < CHECK_PARALLEL
                && let Some(id) = ids.next()
            {
                let (http, token) = (http.clone(), token.to_owned());
                checks.spawn(async move {
                    let open = relink::playable(&http, &token, &id).await == Some(true);
                    open.then_some(id)
                });
            }
            match checks.join_next().await {
                Some(found) => open.extend(found.ok().flatten()),
                None => break,
            }
        }
    };
    let _ = tokio::time::timeout(CHECK_WAIT, run).await;
    open
}

/// Проверяет звук треков, которых не было в ответе с аккаунтом.
async fn check(http: &reqwest::Client, token: &str, tracks: &mut [Track], had: &HashSet<String>) {
    let added = |track: &Track| !track.available && !had.contains(&track.id);
    let ids = tracks.iter().filter(|track| added(track));
    let open = playing(http, token, ids.map(|track| track.id.clone()).collect()).await;
    for track in tracks {
        if open.contains(&track.id) {
            track.available = true;
        }
    }
}

fn track_ids(tracks: &[Track]) -> HashSet<String> {
    tracks.iter().map(|track| track.id.clone()).collect()
}

/// Альбом или исполнитель, которого с этим аккаунтом не видно.
fn hidden<T>(found: &Result<T, ApiError>) -> bool {
    matches!(
        found,
        Err(ApiError::NotFound | ApiError::Forbidden | ApiError::InvalidResponse)
    )
}

/// Ставит в `items` то, что есть только у гостя, на те же места. `known` —
/// номера с прошлых страниц.
fn merge<T>(items: &mut Vec<T>, guest: Vec<T>, known: &HashSet<String>, id: impl Fn(&T) -> &str) {
    let mut seen: HashSet<String> = items.iter().map(|item| id(item).to_owned()).collect();
    for (place, item) in guest.into_iter().enumerate() {
        if known.contains(id(&item)) || !seen.insert(id(&item).to_owned()) {
            continue;
        }
        items.insert(place.min(items.len()), item);
    }
}

fn merge_page<T>(
    page: &mut Page<T>,
    guest: Page<T>,
    known: &HashSet<String>,
    id: impl Fn(&T) -> &str,
) {
    page.total = page.total.max(guest.total);
    merge(&mut page.items, guest.items, known, id);
}

fn track_id(track: &Track) -> &str {
    &track.id
}

fn album_id(album: &AlbumCard) -> &str {
    &album.id
}

fn artist_id(artist: &ArtistCard) -> &str {
    &artist.id
}

fn merge_search(result: &mut SearchResult, guest: SearchResult, known: &HashSet<String>) {
    match (&mut result.found, guest.found) {
        (Found::All(all), Found::All(guest)) => {
            // Лучший результат гостя берём, только если с аккаунтом его нет.
            let missing = match &guest.best {
                Some(Best::Track(best)) => all.tracks.iter().all(|track| track.id != best.id),
                Some(Best::Album(best)) => all.albums.iter().all(|album| album.id != best.id),
                Some(Best::Artist(best)) => all.artists.iter().all(|artist| artist.id != best.id),
                Some(Best::Playlist(_)) | None => false,
            };
            if all.best.is_none() || missing {
                let best = match guest.best {
                    Some(Best::Track(track)) => Some(Best::Track(Track {
                        available: false,
                        ..track
                    })),
                    best => best,
                };
                all.best = best.or(all.best.take());
            }
            merge(
                Arc::make_mut(&mut all.tracks),
                unchecked(Arc::unwrap_or_clone(guest.tracks)),
                known,
                track_id,
            );
            merge(&mut all.albums, guest.albums, known, album_id);
            merge(&mut all.artists, guest.artists, known, artist_id);
        }
        (Found::Tracks(page), Found::Tracks(mut guest)) => {
            guest.items = unchecked(guest.items);
            merge_page(page, guest, known, track_id);
        }
        (Found::Albums(page), Found::Albums(guest)) => merge_page(page, guest, known, album_id),
        (Found::Artists(page), Found::Artists(guest)) => merge_page(page, guest, known, artist_id),
        _ => {}
    }
}

/// Поиск. `known` — номера, которые уже на экране.
pub async fn search(
    http: &reqwest::Client,
    token: &str,
    text: &str,
    kind: SearchKind,
    page: u32,
    known: &HashSet<String>,
) -> Result<SearchResult, ApiError> {
    let main = api::search(http, token, text, kind, page);
    if kind == SearchKind::Playlists {
        return main.await;
    }
    let (mut found, guest) = both(main, api::search(http, GUEST, text, kind, page)).await;
    if let (Ok(found), Some(guest)) = (&mut found, guest) {
        let had = match &found.found {
            Found::All(all) => track_ids(&all.tracks),
            Found::Tracks(page) => track_ids(&page.items),
            _ => HashSet::new(),
        };
        merge_search(found, guest, known);
        match &mut found.found {
            Found::All(all) => {
                let tracks = Arc::make_mut(&mut all.tracks);
                check(http, token, tracks, &had).await;
                if let Some(Best::Track(best)) = &mut all.best
                    && !best.available
                {
                    best.available = match tracks.iter().find(|track| track.id == best.id) {
                        Some(track) => track.available,
                        None => relink::playable(http, token, &best.id).await == Some(true),
                    };
                }
            }
            Found::Tracks(page) => check(http, token, &mut page.items, &had).await,
            _ => {}
        }
    }
    found
}

/// Альбом. Гостем спрашиваем, только если с аккаунтом его нет.
pub async fn album(http: &reqwest::Client, token: &str, id: &str) -> Result<Album, ApiError> {
    let found = api::fetch_album(http, token, id).await;
    let empty = found.as_ref().is_ok_and(|album| album.tracks.is_empty());
    if (!hidden(&found) && !empty) || crate::storage::test_hooks_active() {
        return found;
    }
    match tokio::time::timeout(GUEST_WAIT, api::fetch_album(http, GUEST, id)).await {
        Ok(Ok(mut album)) => {
            album.tracks = unchecked(album.tracks);
            check(http, token, &mut album.tracks, &HashSet::new()).await;
            Ok(album)
        }
        _ => found,
    }
}

fn merge_artist(artist: &mut Artist, guest: Artist) {
    let known = HashSet::new();
    artist.card.tracks = artist.card.tracks.max(guest.card.tracks);
    artist.card.albums = artist.card.albums.max(guest.card.albums);
    if artist.card.cover_uri.is_none() {
        artist.card.cover_uri = guest.card.cover_uri;
    }
    merge(
        &mut artist.popular,
        unchecked(guest.popular),
        &known,
        track_id,
    );
    merge(&mut artist.albums, guest.albums, &known, album_id);
}

/// Страница исполнителя вместе со скрытыми альбомами.
pub async fn artist(http: &reqwest::Client, token: &str, id: &str) -> Result<Artist, ApiError> {
    let main = api::fetch_artist(http, token, id);
    let (mut found, guest) = both(main, api::fetch_artist(http, GUEST, id)).await;
    let Some(guest) = guest else {
        return found;
    };
    let mut had = HashSet::new();
    let gone = hidden(&found);
    match &mut found {
        Ok(artist) => {
            had = track_ids(&artist.popular);
            merge_artist(artist, guest);
        }
        Err(_) if gone => {
            found = Ok(Artist {
                popular: unchecked(guest.popular),
                ..guest
            });
        }
        Err(_) => {}
    }
    if let Ok(artist) = &mut found {
        check(http, token, &mut artist.popular, &had).await;
    }
    found
}

/// Страница «Все треки» исполнителя.
pub async fn artist_tracks(
    http: &reqwest::Client,
    token: &str,
    id: &str,
    page: u32,
    known: &HashSet<String>,
) -> Result<Page<Track>, ApiError> {
    let main = api::fetch_artist_tracks(http, token, id, page);
    let (mut found, guest) = both(main, api::fetch_artist_tracks(http, GUEST, id, page)).await;
    let Some(mut guest) = guest else {
        return found;
    };
    guest.items = unchecked(guest.items);
    let mut had = HashSet::new();
    let gone = hidden(&found);
    match &mut found {
        Ok(tracks) => {
            had = track_ids(&tracks.items);
            merge_page(tracks, guest, known, track_id);
        }
        Err(_) if gone => found = Ok(guest),
        Err(_) => {}
    }
    if let Ok(tracks) = &mut found {
        check(http, token, &mut tracks.items, &had).await;
    }
    found
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::api::AllFound;

    fn artist(id: &str) -> ArtistCard {
        ArtistCard {
            id: id.to_owned(),
            name: id.to_owned(),
            cover_uri: None,
            tracks: None,
            albums: None,
        }
    }

    fn artists(ids: &[&str]) -> Vec<ArtistCard> {
        ids.iter().map(|id| artist(id)).collect()
    }

    fn all(best: &str, ids: &[&str]) -> SearchResult {
        SearchResult {
            found: Found::All(Box::new(AllFound {
                best: Some(Best::Artist(artist(best))),
                artists: artists(ids),
                ..AllFound::default()
            })),
            corrected: None,
        }
    }

    fn merged(mut main: SearchResult, guest: SearchResult) -> (Option<String>, Vec<String>) {
        merge_search(&mut main, guest, &HashSet::new());
        let Found::All(all) = main.found else {
            return (None, Vec::new());
        };
        let best = match all.best {
            Some(Best::Artist(card)) => Some(card.id),
            _ => None,
        };
        (best, all.artists.into_iter().map(|card| card.id).collect())
    }

    #[test]
    fn hidden_items_take_their_places() {
        let (best, ids) = merged(all("b", &["b", "d"]), all("a", &["a", "b", "c", "d"]));
        assert_eq!(best.as_deref(), Some("a"));
        assert_eq!(ids, ["a", "b", "c", "d"]);
    }

    #[test]
    fn visible_best_result_stays() {
        let (best, ids) = merged(all("b", &["b", "a"]), all("a", &["a", "b"]));
        assert_eq!(best.as_deref(), Some("b"));
        assert_eq!(ids, ["b", "a"]);
    }

    #[test]
    fn next_page_does_not_repeat_what_is_on_screen() {
        let mut page = Page {
            items: artists(&["c"]),
            total: 3,
        };
        let guest = Page {
            items: artists(&["b", "c", "d"]),
            total: 4,
        };
        let known = HashSet::from(["a".to_owned(), "b".to_owned()]);
        merge_page(&mut page, guest, &known, artist_id);
        let ids: Vec<&str> = page.items.iter().map(artist_id).collect();
        assert_eq!((ids, page.total), (vec!["c", "d"], 4));
    }

    #[test]
    fn guest_track_is_unavailable_until_checked() {
        let track = |id: &str| Track {
            id: id.to_owned(),
            title: None,
            version: None,
            artists: Vec::new(),
            album_id: None,
            album_title: None,
            duration: None,
            available: true,
            cover_uri: None,
            warning: crate::api::Warning::None,
            loudness: None,
            lyrics: None,
        };
        let result = |ids: &[&str]| SearchResult {
            found: Found::All(Box::new(AllFound {
                best: ids.first().map(|id| Best::Track(track(id))),
                tracks: Arc::new(ids.iter().map(|id| track(id)).collect()),
                ..AllFound::default()
            })),
            corrected: None,
        };
        let mut main = result(&["own"]);
        merge_search(&mut main, result(&["guest", "own"]), &HashSet::new());
        let Found::All(all) = main.found else {
            panic!("не та вкладка");
        };
        let shown: Vec<_> = all.tracks.iter().map(|t| (&*t.id, t.available)).collect();
        assert_eq!(shown, [("guest", false), ("own", true)]);
        assert!(matches!(all.best, Some(Best::Track(best)) if !best.available));
    }

    #[tokio::test]
    async fn guest_failure_changes_nothing() {
        let (main, guest) = both(async { Ok(1) }, async { Err(ApiError::NotFound) }).await;
        assert!(matches!(main, Ok(1)));
        assert_eq!(guest, None);
    }
}
