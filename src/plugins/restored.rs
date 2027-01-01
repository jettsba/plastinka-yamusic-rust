//! Удалённое из каталога Яндекса, которое знает список FckCensor.
//!
//! У части исполнителей удалены все треки (например, FACE). Список хранит их
//! под своими номерами: от [`OWN_TRACKS`] у треков, у альбомов тоже свои.
//! Яндекс о таких номерах не знает, поэтому треки, альбомы, страницу
//! исполнителя и поиск дополняем сами. Звук — по ссылке из хранилищ списка,
//! поэтому треки остаются `available: false`: без плагина они не играют.

use std::collections::HashSet;
use std::sync::Arc;
use std::time::Duration;

use super::fckcensor::{CensorList, normalize};
use crate::api::{
    self, Album, AlbumCard, AlbumKind, ApiError, Artist, ArtistCard, ArtistRef, Best, Found,
    LyricsInfo, Page, SearchResult, Track, Warning,
};

/// С этого номера идут треки, которых в Яндексе нет.
const OWN_TRACKS: u64 = 600_000_000_000_000;
/// Сколько найденного в списке добавлять в поиск.
const SEARCH_TRACKS: usize = 10;
const SEARCH_ALBUMS: usize = 5;
const SEARCH_ARTISTS: usize = 3;

/// Трек есть только в списке: Яндексу его номер слать нельзя.
pub fn own_track(id: &str) -> bool {
    id.parse::<u64>().is_ok_and(|id| id >= OWN_TRACKS)
}

fn by_artist(artists: &[ArtistRef], id: &str) -> bool {
    artists
        .iter()
        .any(|artist| artist.id.as_deref() == Some(id))
}

fn count(len: usize) -> Option<u32> {
    u32::try_from(len).ok()
}

impl CensorList {
    /// Трек целиком из списка: нужны название, исполнители и звук.
    pub fn listed_track(&self, id: &str) -> Option<Track> {
        let patch = self.tracks.get(id)?;
        self.urls.get(id)?;
        let album = self
            .track_albums
            .get(id)
            .and_then(|album| Some((album, self.albums.get(album)?)));
        Some(Track {
            id: id.to_owned(),
            title: Some(patch.title.clone()?),
            version: None,
            artists: patch.artists.clone()?,
            album_id: album.map(|(id, _)| id.clone()),
            album_title: album.and_then(|(_, album)| album.title.clone()),
            duration: self.durations.get(id).copied().map(Duration::from_millis),
            available: false,
            cover_uri: patch
                .cover_uri
                .clone()
                .or_else(|| album.and_then(|(_, album)| album.cover_uri.clone())),
            warning: Warning::None,
            loudness: None,
            // У Яндекса текста точно нет: ищем сразу в запасном источнике.
            lyrics: Some(LyricsInfo {
                synced: false,
                text: false,
            }),
        })
    }

    /// Карточка альбома целиком из списка. Исполнителей может не быть: тогда
    /// берём их у первого трека.
    fn listed_album(&self, id: &str) -> Option<AlbumCard> {
        let patch = self.albums.get(id)?;
        let artists = patch.artists.clone().or_else(|| {
            patch
                .volumes
                .iter()
                .find_map(|track| self.tracks.get(track)?.artists.clone())
        })?;
        Some(AlbumCard {
            id: id.to_owned(),
            title: patch.title.clone()?,
            version: None,
            year: patch.year(),
            kind: if patch.volumes.len() == 1 {
                AlbumKind::Single
            } else {
                AlbumKind::Album
            },
            artists,
            cover_uri: patch.cover_uri.clone(),
            track_count: count(patch.volumes.len()),
            available: true,
        })
    }

    /// Треки исполнителя из списка: сначала популярные, дальше по номеру.
    fn artist_tracks(&self, artist: &str) -> Vec<Track> {
        let popular = self.popular.get(artist).map_or(&[][..], Vec::as_slice);
        let place = |id: &str| {
            popular
                .iter()
                .position(|popular| popular == id)
                .unwrap_or(popular.len())
        };
        let mut tracks: Vec<Track> = self
            .tracks
            .iter()
            .filter(|(_, patch)| {
                patch
                    .artists
                    .as_deref()
                    .is_some_and(|artists| by_artist(artists, artist))
            })
            .filter_map(|(id, _)| self.listed_track(id))
            .collect();
        tracks.sort_by(|a, b| {
            (place(&a.id), a.id.len(), &a.id).cmp(&(place(&b.id), b.id.len(), &b.id))
        });
        tracks
    }

    /// Альбомы из списка, свежие первыми.
    fn listed_albums(&self) -> Vec<AlbumCard> {
        let mut ids: Vec<&String> = self.albums.keys().collect();
        let released = |id: &str| self.albums.get(id).and_then(|album| album.released.clone());
        ids.sort_by(|a, b| released(b).cmp(&released(a)).then_with(|| a.cmp(b)));
        ids.into_iter()
            .filter_map(|id| self.listed_album(id))
            .collect()
    }
}

/// Треки по номерам, в том же порядке: свои — из списка, остальные — у
/// Яндекса.
pub async fn tracks(
    http: &reqwest::Client,
    token: &str,
    list: &CensorList,
    ids: &[String],
) -> Result<Vec<Track>, ApiError> {
    let real: Vec<String> = ids.iter().filter(|id| !own_track(id)).cloned().collect();
    let fetched = if real.is_empty() {
        Vec::new()
    } else {
        api::fetch_tracks(http, token, &real, |_| {}).await?
    };
    Ok(ids
        .iter()
        .filter_map(|id| {
            fetched
                .iter()
                .find(|track| track.id == *id)
                .cloned()
                .or_else(|| list.listed_track(id))
        })
        .collect())
}

/// Ответ Яндекса про альбом; удалённый альбом собираем из списка.
pub async fn album(
    http: &reqwest::Client,
    token: &str,
    list: &CensorList,
    id: &str,
    found: Result<Album, ApiError>,
) -> Result<Album, ApiError> {
    if !matches!(found, Err(ApiError::NotFound | ApiError::InvalidResponse)) {
        return found;
    }
    let (Some(card), Some(patch)) = (list.listed_album(id), list.albums.get(id)) else {
        return found;
    };
    let tracks = tracks(http, token, list, &patch.volumes).await?;
    Ok(Album { card, tracks })
}

/// Дополняет страницу исполнителя тем, что удалено из Яндекса.
pub fn artist(list: &CensorList, artist: &mut Artist) {
    let id = artist.card.id.clone();
    let mut tracks = list.artist_tracks(&id);
    tracks.retain(|track| artist.popular.iter().all(|known| known.id != track.id));
    let mut albums = list.listed_albums();
    albums.retain(|album| {
        by_artist(&album.artists, &id) && artist.albums.iter().all(|known| known.id != album.id)
    });
    let grow =
        |known: Option<u32>, added: usize| Some(known.unwrap_or(0).saturating_add(count(added)?));
    if !tracks.is_empty() {
        artist.card.tracks = grow(artist.card.tracks, tracks.len());
        artist.popular.extend(tracks);
    }
    if !albums.is_empty() {
        artist.card.albums = grow(artist.card.albums, albums.len());
        if artist.card.cover_uri.is_none() {
            artist.card.cover_uri = albums.iter().find_map(|album| album.cover_uri.clone());
        }
        artist.albums.extend(albums);
        // Сортировка устойчивая: порядок внутри года не меняется.
        artist
            .albums
            .sort_by_key(|album| std::cmp::Reverse(album.year));
    }
}

/// Дополняет «Все треки» исполнителя. Свои треки идут в конце первой
/// страницы, а общее число растёт на каждой: иначе догрузка встанет раньше.
pub fn artist_tracks(list: &CensorList, artist: &str, page: u32, found: &mut Page<Track>) {
    let mut tracks = list.artist_tracks(artist);
    found.total = found.total.saturating_add(tracks.len());
    if page == 0 {
        tracks.retain(|track| found.items.iter().all(|known| known.id != track.id));
        found.items.extend(tracks);
    }
}

/// Ставит `add` в начало `items`, без тех, кто уже найден.
fn put_first<T>(items: &mut Vec<T>, add: Vec<T>, id: impl Fn(&T) -> &str) -> usize {
    let known: HashSet<String> = items.iter().map(|item| id(item).to_owned()).collect();
    let add: Vec<T> = add
        .into_iter()
        .filter(|item| !known.contains(id(item)))
        .collect();
    let added = add.len();
    items.splice(0..0, add);
    added
}

/// Дополняет первую страницу поиска.
pub fn search(list: &CensorList, query: &str, result: &mut SearchResult) {
    let query = normalize(query);
    let words: Vec<&str> = query.split_whitespace().collect();
    if words.is_empty() {
        return;
    }
    let matches = |title: &str, artists: &[ArtistRef]| {
        let text = normalize(&format!("{title} {}", api::artists_text(artists)));
        words.iter().all(|word| text.contains(word))
    };
    // Сначала точное название, потом начало названия, потом остальное.
    let rank = |title: &str| {
        let title = normalize(title);
        (title != query, !title.starts_with(&query))
    };
    let tracks = || {
        let mut tracks: Vec<Track> = list
            .tracks
            .keys()
            .filter_map(|id| list.listed_track(id))
            .filter(|track| matches(track.title.as_deref().unwrap_or_default(), &track.artists))
            .collect();
        tracks.sort_by_cached_key(|track| {
            (
                rank(track.title.as_deref().unwrap_or_default()),
                track.id.clone(),
            )
        });
        tracks.truncate(SEARCH_TRACKS);
        tracks
    };
    let albums = || {
        let mut albums = list.listed_albums();
        albums.retain(|album| matches(&album.title, &album.artists));
        albums.sort_by_key(|album| rank(&album.title));
        albums.truncate(SEARCH_ALBUMS);
        albums
    };
    // Исполнители, чьи треки остались только в списке.
    let artists = || {
        let mut seen = HashSet::new();
        let mut artists: Vec<&ArtistRef> = list
            .tracks
            .iter()
            .filter(|(id, _)| own_track(id))
            .filter_map(|(_, patch)| patch.artists.as_deref())
            .flatten()
            .filter(|artist| normalize(&artist.name).starts_with(&query))
            .filter(|artist| artist.id.as_ref().is_some_and(|id| seen.insert(id.clone())))
            .collect();
        artists.sort_by(|a, b| (rank(&a.name), &a.id).cmp(&(rank(&b.name), &b.id)));
        artists.truncate(SEARCH_ARTISTS);
        let albums = list.listed_albums();
        artists
            .into_iter()
            .filter_map(|artist| {
                let id = artist.id.clone()?;
                let own = || albums.iter().filter(|album| by_artist(&album.artists, &id));
                Some(ArtistCard {
                    name: artist.name.clone(),
                    cover_uri: own().find_map(|album| album.cover_uri.clone()),
                    tracks: count(list.artist_tracks(&id).len()),
                    albums: count(own().count()),
                    id,
                })
            })
            .collect::<Vec<_>>()
    };
    match &mut result.found {
        Found::All(all) => {
            put_first(Arc::make_mut(&mut all.tracks), tracks(), |track| &track.id);
            put_first(&mut all.albums, albums(), |album| &album.id);
            let artists = artists();
            // У Яндекса от исполнителя ничего не осталось, и лучшим он
            // ставит тёзку. Ищут скорее того, кого здесь вернули.
            let wanted = artists
                .iter()
                .find(|card| list.popular.contains_key(&card.id) && normalize(&card.name) == query);
            if let Some(card) = wanted
                && matches!(all.best, None | Some(Best::Artist(_)))
            {
                all.best = Some(Best::Artist(card.clone()));
            }
            put_first(&mut all.artists, artists, |artist| &artist.id);
        }
        Found::Tracks(page) => {
            page.total += put_first(&mut page.items, tracks(), |track| &track.id);
        }
        Found::Albums(page) => {
            page.total += put_first(&mut page.items, albums(), |album| &album.id);
        }
        Found::Artists(page) => {
            page.total += put_first(&mut page.items, artists(), |artist| &artist.id);
        }
        Found::Playlists(_) => {}
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::api::AllFound;
    use crate::plugins::fckcensor::parse_list;

    const LIST: &str = r#"{"sources": [{
      "tracks": {
        "600000001000001": {"title": "Бургер", "artists": [{"id": 5330511, "name": "FACE"}]},
        "600000001000002": {"title": "Слайм", "artists": [{"id": 5330511, "name": "FACE"}]},
        "600000001000003": {"title": "Без звука", "artists": [{"id": 5330511, "name": "FACE"}]},
        "77": {"__fckCensor": {"lyrics": "example.invalid/77.lrc"}}
      },
      "albums": {
        "2000000001": {
          "title": "SLIME", "releaseDate": "2019-02-01T00:00:00+03:00",
          "coverUri": "raw.githubusercontent.com/fcensor-data/x/covers/1.jpg",
          "artists": [{"id": 5330511, "name": "FACE"}],
          "volumes": [[{"id": "600000001000002"}, {"id": "600000001000001"}]]
        },
        "2000000002": {"volumes": [[{"id": 5}]]}
      },
      "artists": {"5330511": {"__fckCensor": {"popular": ["600000001000002"]}}},
      "tracksStorages": [{
        "urlTemplate": "example.invalid/%%",
        "trackIds": [{"id": 600000001000001, "durationMs": 116000}, 600000001000002]
      }]
    }]}"#;

    fn list() -> CensorList {
        parse_list(LIST.as_bytes()).unwrap()
    }

    fn ids(tracks: &[Track]) -> Vec<&str> {
        tracks.iter().map(|track| track.id.as_str()).collect()
    }

    fn empty_artist() -> Artist {
        Artist {
            card: ArtistCard {
                id: "5330511".to_owned(),
                name: "FACE".to_owned(),
                cover_uri: None,
                tracks: Some(0),
                albums: Some(0),
            },
            listeners: None,
            popular: Vec::new(),
            albums: Vec::new(),
        }
    }

    #[test]
    fn deleted_artist_gets_tracks_and_albums_back() {
        let mut page = empty_artist();
        artist(&list(), &mut page);
        // Популярный первым, трек без звука не попадает.
        assert_eq!(ids(&page.popular), ["600000001000002", "600000001000001"]);
        assert_eq!((page.card.tracks, page.card.albums), (Some(2), Some(1)));
        assert_eq!(page.albums[0].title, "SLIME");
        assert_eq!(page.albums[0].year, Some(2019));
        let burger = &page.popular[1];
        assert_eq!(burger.duration, Some(Duration::from_secs(116)));
        assert_eq!(burger.album_id.as_deref(), Some("2000000001"));
        assert_eq!(burger.cover_uri, page.albums[0].cover_uri);
        // В счётчике и треки, у которых список меняет только звук.
        let mut counted = list();
        assert_eq!(counted.track_count(), 3);
        counted.urls.insert("5".to_owned(), String::new());
        assert_eq!(counted.track_count(), 4);
        // Повторно ничего не добавляется.
        let once = page.clone();
        artist(&list(), &mut page);
        assert_eq!(page, once);
    }

    #[test]
    fn all_tracks_total_grows_on_every_page() {
        let mut first = Page {
            items: Vec::new(),
            total: 100,
        };
        let mut second = first.clone();
        artist_tracks(&list(), "5330511", 0, &mut first);
        artist_tracks(&list(), "5330511", 1, &mut second);
        assert_eq!((first.items.len(), first.total), (2, 102));
        assert_eq!((second.items.len(), second.total), (0, 102));
    }

    #[test]
    fn search_finds_what_yandex_lost() {
        let found = |query: &str| {
            let mut result = SearchResult {
                found: Found::All(Box::default()),
                corrected: None,
            };
            search(&list(), query, &mut result);
            match result.found {
                Found::All(all) => *all,
                _ => AllFound::default(),
            }
        };
        let face = found("Face");
        assert_eq!(face.artists[0].id, "5330511");
        assert!(matches!(&face.best, Some(Best::Artist(card)) if card.id == "5330511"));
        assert_eq!(found("fac").best, None);
        assert_eq!((face.tracks.len(), face.albums.len()), (2, 1));
        assert_eq!(ids(&found("face бургер").tracks), ["600000001000001"]);
        assert!(found("arcade fire").is_empty());
        assert!(found("  ").is_empty());
    }

    #[tokio::test]
    async fn deleted_album_is_built_from_the_list() {
        let http = reqwest::Client::new();
        let list = list();
        let found = album(&http, "", &list, "2000000001", Err(ApiError::NotFound)).await;
        let found = found.unwrap();
        // Порядок — как в составе альбома.
        assert_eq!(ids(&found.tracks), ["600000001000002", "600000001000001"]);
        // Альбома нет и в списке — ошибка остаётся.
        let missing = album(&http, "", &list, "9", Err(ApiError::NotFound)).await;
        assert!(matches!(missing, Err(ApiError::NotFound)));
    }

    #[test]
    fn only_list_numbers_are_own() {
        assert!(own_track("600000001000001"));
        assert!(!own_track("77805330"));
        assert!(!own_track("a1b2"));
        // Запись только с текстом песни ничего не подменяет.
        assert!(!list().tracks.contains_key("77"));
    }
}
