//! Типы протокола плагина (`packaging/decky/PROTOCOL.md`). Имена полей и
//! команд — договор с панелью. Значения «нет» в сообщения не попадают.

use serde::{Deserialize, Serialize};

use crate::ui::queue::ListKey;

/// Номер версии протокола в `hello`.
pub const PROTOCOL: u32 = 1;

/// Секунды с точностью до 0,1.
pub fn tenth(seconds: f64) -> f64 {
    (seconds * 10.0).round() / 10.0
}

/// Команда панели: одна строка в stdin.
#[derive(Debug, Clone, PartialEq, Deserialize)]
#[serde(tag = "cmd", rename_all = "snake_case")]
pub enum Command {
    Login,
    Retry,
    Logout,
    Toggle,
    Next,
    Previous,
    Seek {
        position: f64,
    },
    Volume {
        value: f64,
    },
    Like,
    Dislike,
    Shuffle,
    Repeat,
    Wave,
    Section {
        name: Section,
    },
    Open {
        target: Target,
        #[serde(default)]
        play: bool,
    },
    Back,
    Search {
        text: String,
    },
    Play {
        group: usize,
        index: usize,
        id: String,
    },
    PlayAll {
        group: usize,
        #[serde(default)]
        shuffle: bool,
    },
    More,
}

/// Раздел панели. `Page` — открытый альбом, исполнитель или плейлист.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "snake_case")]
pub enum Section {
    Home,
    Liked,
    Playlists,
    Albums,
    Artists,
    Search,
    Page,
}

/// Что открыть по команде `open`; то же приходит в карточке.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "snake_case")]
pub enum Target {
    Album(String),
    Artist(String),
    Playlist { owner: String, kind: String },
}

/// Сообщение программы: одна строка в stdout.
#[derive(Debug, Clone, PartialEq, Serialize)]
#[serde(tag = "type", rename_all = "snake_case")]
pub enum Outgoing {
    Hello(Hello),
    Screen(Screen),
    Player(Player),
    View(View),
    Toast(Toast),
}

/// Первая строка после запуска.
#[derive(Debug, Clone, PartialEq, Serialize)]
pub struct Hello {
    pub protocol: u32,
    pub version: String,
}

/// Короткое сообщение.
#[derive(Debug, Clone, PartialEq, Serialize)]
pub struct Toast {
    pub text: String,
}

/// Что на экране.
#[derive(Debug, Clone, PartialEq, Serialize)]
#[serde(tag = "name", rename_all = "snake_case")]
pub enum Screen {
    Starting,
    Login(Login),
    Checking,
    Paywall {
        title: String,
        text: String,
        hint: String,
        checking: bool,
        #[serde(skip_serializing_if = "Option::is_none")]
        error: Option<String>,
    },
    Problem {
        title: String,
        text: String,
        #[serde(skip_serializing_if = "Option::is_none")]
        retry_in: Option<u64>,
    },
    Main {
        account: String,
        saved: bool,
    },
}

/// Шаг входа по коду.
#[derive(Clone, PartialEq, Serialize)]
#[serde(tag = "step", rename_all = "snake_case")]
pub enum Login {
    Idle {
        #[serde(skip_serializing_if = "Option::is_none")]
        notice: Option<String>,
    },
    Requesting,
    Waiting {
        code: String,
        url: String,
        expires_in: u64,
    },
    Finishing {
        code: String,
        url: String,
    },
    Expired,
    Failed {
        error: String,
    },
}

// Код входа в отладочный вывод не попадает.
impl std::fmt::Debug for Login {
    fn fmt(&self, f: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        f.write_str(match self {
            Self::Idle { .. } => "Login::Idle",
            Self::Requesting => "Login::Requesting",
            Self::Waiting { .. } => "Login::Waiting",
            Self::Finishing { .. } => "Login::Finishing",
            Self::Expired => "Login::Expired",
            Self::Failed { .. } => "Login::Failed",
        })
    }
}

/// Плеер. Позиция отдельно: сравнивать с отправленным нужно без неё.
#[derive(Debug, Clone, PartialEq, Serialize)]
pub struct Player {
    pub position: f64,
    #[serde(flatten)]
    pub state: PlayerState,
}

/// Всё о плеере, кроме позиции.
#[derive(Debug, Clone, PartialEq, Serialize)]
pub struct PlayerState {
    #[serde(skip_serializing_if = "Option::is_none")]
    pub track: Option<Track>,
    pub playing: bool,
    pub buffering: bool,
    pub volume: f64,
    pub liked: bool,
    pub shuffle: bool,
    pub repeat: Repeat,
    pub wave: bool,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub source: Option<String>,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize)]
#[serde(rename_all = "snake_case")]
pub enum Repeat {
    Off,
    All,
    One,
}

/// Трек в плеере.
#[derive(Debug, Clone, PartialEq, Serialize)]
pub struct Track {
    pub id: String,
    pub title: String,
    pub artists: String,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub cover: Option<String>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub duration: Option<f64>,
    pub explicit: bool,
}

/// Список под плеером.
#[derive(Debug, Clone, PartialEq, Serialize)]
pub struct View {
    pub section: Section,
    pub title: String,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub note: Option<String>,
    pub depth: usize,
    pub loading: bool,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub error: Option<String>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub empty: Option<String>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub cover: Option<String>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub query: Option<String>,
    pub groups: Vec<Group>,
}

/// Блок списка с заголовком.
#[derive(Debug, Clone, PartialEq, Serialize)]
pub struct Group {
    pub title: String,
    /// Сколько строк всего: присылается не всё.
    pub total: usize,
    #[serde(flatten)]
    pub items: Items,
    /// Список треков библиотеки: по нему команда `play` его находит.
    #[serde(skip)]
    pub key: Option<ListKey>,
}

/// В группе либо треки, либо карточки.
#[derive(Debug, Clone, PartialEq, Serialize)]
#[serde(rename_all = "snake_case")]
pub enum Items {
    Tracks(Vec<Row>),
    Cards(Vec<Card>),
}

/// Строка трека.
#[derive(Debug, Clone, PartialEq, Serialize)]
pub struct Row {
    pub index: usize,
    pub id: String,
    pub title: String,
    pub artists: String,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub duration: Option<f64>,
    pub current: bool,
    pub available: bool,
    pub explicit: bool,
}

/// Карточка альбома, исполнителя или плейлиста.
#[derive(Debug, Clone, PartialEq, Serialize)]
pub struct Card {
    pub kind: CardKind,
    pub title: String,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub note: Option<String>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub cover: Option<String>,
    pub target: Target,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize)]
#[serde(rename_all = "snake_case")]
pub enum CardKind {
    Playlist,
    Album,
    Artist,
}

#[cfg(test)]
mod tests {
    use super::*;
    use serde_json::{Value, json};

    fn value(message: &Outgoing) -> Value {
        serde_json::to_value(message).unwrap()
    }

    #[test]
    fn every_command_of_the_protocol_parses() {
        let lines = [
            (r#"{"cmd":"login"}"#, Command::Login),
            (r#"{"cmd":"retry"}"#, Command::Retry),
            (r#"{"cmd":"logout"}"#, Command::Logout),
            (r#"{"cmd":"toggle"}"#, Command::Toggle),
            (r#"{"cmd":"next"}"#, Command::Next),
            (r#"{"cmd":"previous"}"#, Command::Previous),
            (
                r#"{"cmd":"seek","position":61.5}"#,
                Command::Seek { position: 61.5 },
            ),
            (
                r#"{"cmd":"volume","value":0.5}"#,
                Command::Volume { value: 0.5 },
            ),
            (r#"{"cmd":"like"}"#, Command::Like),
            (r#"{"cmd":"dislike"}"#, Command::Dislike),
            (r#"{"cmd":"shuffle"}"#, Command::Shuffle),
            (r#"{"cmd":"repeat"}"#, Command::Repeat),
            (r#"{"cmd":"wave"}"#, Command::Wave),
            (
                r#"{"cmd":"section","name":"liked"}"#,
                Command::Section {
                    name: Section::Liked,
                },
            ),
            (
                r#"{"cmd":"open","target":{"album":"1"},"play":false}"#,
                Command::Open {
                    target: Target::Album("1".to_owned()),
                    play: false,
                },
            ),
            (
                r#"{"cmd":"open","target":{"playlist":{"owner":"1","kind":"3"}}}"#,
                Command::Open {
                    target: Target::Playlist {
                        owner: "1".to_owned(),
                        kind: "3".to_owned(),
                    },
                    play: false,
                },
            ),
            (r#"{"cmd":"back"}"#, Command::Back),
            (
                r#"{"cmd":"search","text":"…"}"#,
                Command::Search {
                    text: "…".to_owned(),
                },
            ),
            (
                r#"{"cmd":"play","group":0,"index":5,"id":"1"}"#,
                Command::Play {
                    group: 0,
                    index: 5,
                    id: "1".to_owned(),
                },
            ),
            (
                r#"{"cmd":"play_all","group":0,"shuffle":false}"#,
                Command::PlayAll {
                    group: 0,
                    shuffle: false,
                },
            ),
            (r#"{"cmd":"more"}"#, Command::More),
        ];
        for (line, command) in lines {
            assert_eq!(
                serde_json::from_str::<Command>(line).unwrap(),
                command,
                "{line}"
            );
        }
    }

    #[test]
    fn unknown_and_broken_commands_are_errors() {
        for line in [
            r#"{"cmd":"explode"}"#,
            r#"{"cmd":"seek"}"#,
            r#"{"cmd":"seek","position":"a"}"#,
            r#"{"cmd":"play","group":-1,"index":0,"id":"1"}"#,
            r#"{"cmd":"section","name":"history"}"#,
            r#"{}"#,
            r#"[1]"#,
            "{",
            "",
        ] {
            assert!(serde_json::from_str::<Command>(line).is_err(), "{line}");
        }
    }

    #[test]
    fn hello_toast_and_screens_match_the_protocol() {
        let cases = [
            (
                Outgoing::Hello(Hello {
                    protocol: PROTOCOL,
                    version: "1.0.3".to_owned(),
                }),
                json!({"type":"hello","protocol":1,"version":"1.0.3"}),
            ),
            (
                Outgoing::Toast(Toast {
                    text: "…".to_owned(),
                }),
                json!({"type":"toast","text":"…"}),
            ),
            (
                Outgoing::Screen(Screen::Starting),
                json!({"type":"screen","name":"starting"}),
            ),
            (
                Outgoing::Screen(Screen::Login(Login::Idle {
                    notice: Some("Вход больше не действует.".to_owned()),
                })),
                json!({"type":"screen","name":"login","step":"idle",
                    "notice":"Вход больше не действует."}),
            ),
            (
                Outgoing::Screen(Screen::Login(Login::Requesting)),
                json!({"type":"screen","name":"login","step":"requesting"}),
            ),
            (
                Outgoing::Screen(Screen::Login(Login::Waiting {
                    code: "abcd1234".to_owned(),
                    url: "ya.ru/device".to_owned(),
                    expires_in: 300,
                })),
                json!({"type":"screen","name":"login","step":"waiting",
                    "code":"abcd1234","url":"ya.ru/device","expires_in":300}),
            ),
            (
                Outgoing::Screen(Screen::Login(Login::Finishing {
                    code: "abcd1234".to_owned(),
                    url: "ya.ru/device".to_owned(),
                })),
                json!({"type":"screen","name":"login","step":"finishing",
                    "code":"abcd1234","url":"ya.ru/device"}),
            ),
            (
                Outgoing::Screen(Screen::Login(Login::Expired)),
                json!({"type":"screen","name":"login","step":"expired"}),
            ),
            (
                Outgoing::Screen(Screen::Login(Login::Failed {
                    error: "…".to_owned(),
                })),
                json!({"type":"screen","name":"login","step":"failed","error":"…"}),
            ),
            (
                Outgoing::Screen(Screen::Checking),
                json!({"type":"screen","name":"checking"}),
            ),
            (
                Outgoing::Screen(Screen::Paywall {
                    title: "Нужна подписка Плюс".to_owned(),
                    text: "…".to_owned(),
                    hint: "…".to_owned(),
                    checking: false,
                    error: None,
                }),
                json!({"type":"screen","name":"paywall","title":"Нужна подписка Плюс",
                    "text":"…","hint":"…","checking":false}),
            ),
            (
                Outgoing::Screen(Screen::Problem {
                    title: "Нет подключения к интернету".to_owned(),
                    text: "…".to_owned(),
                    retry_in: Some(10),
                }),
                json!({"type":"screen","name":"problem",
                    "title":"Нет подключения к интернету","text":"…","retry_in":10}),
            ),
            (
                Outgoing::Screen(Screen::Main {
                    account: "Имя".to_owned(),
                    saved: true,
                }),
                json!({"type":"screen","name":"main","account":"Имя","saved":true}),
            ),
        ];
        for (message, expected) in cases {
            assert_eq!(value(&message), expected);
        }
    }

    #[test]
    fn player_and_view_match_the_protocol() {
        let player = Outgoing::Player(Player {
            position: tenth(12.41),
            state: PlayerState {
                track: Some(Track {
                    id: "1".to_owned(),
                    title: "…".to_owned(),
                    artists: "…".to_owned(),
                    cover: Some("https://…".to_owned()),
                    duration: Some(tenth(215.3)),
                    explicit: true,
                }),
                playing: true,
                buffering: false,
                volume: 0.7,
                liked: false,
                shuffle: false,
                repeat: Repeat::Off,
                wave: true,
                source: Some("Моя волна".to_owned()),
            },
        });
        assert_eq!(
            value(&player),
            json!({"type":"player","track":{"id":"1","title":"…","artists":"…",
                "cover":"https://…","duration":215.3,"explicit":true},
                "playing":true,"buffering":false,"position":12.4,"volume":0.7,"liked":false,
                "shuffle":false,"repeat":"off","wave":true,"source":"Моя волна"})
        );

        let view = |section, title: &str, note: Option<&str>, depth, groups| {
            Outgoing::View(View {
                section,
                title: title.to_owned(),
                note: note.map(str::to_owned),
                depth,
                loading: false,
                error: None,
                empty: None,
                cover: None,
                query: None,
                groups,
            })
        };
        assert_eq!(
            value(&view(Section::Home, "Моя волна", None, 0, Vec::new())),
            json!({"type":"view","section":"home","title":"Моя волна","depth":0,
                "loading":false,"groups":[]})
        );
        let tracks = Group {
            title: "Треки".to_owned(),
            total: 532,
            items: Items::Tracks(vec![Row {
                index: 0,
                id: "1".to_owned(),
                title: "…".to_owned(),
                artists: "…".to_owned(),
                duration: Some(215.3),
                current: false,
                available: true,
                explicit: false,
            }]),
            key: Some(ListKey::Liked),
        };
        assert_eq!(
            value(&view(
                Section::Liked,
                "Мне нравится",
                Some("532 трека"),
                1,
                vec![tracks]
            )),
            json!({"type":"view","section":"liked","title":"Мне нравится","note":"532 трека",
                "depth":1,"loading":false,"groups":[{"title":"Треки","total":532,"tracks":[
                {"index":0,"id":"1","title":"…","artists":"…","duration":215.3,
                "current":false,"available":true,"explicit":false}]}]})
        );
        let cards = Group {
            title: "Вы собрали".to_owned(),
            total: 12,
            items: Items::Cards(vec![Card {
                kind: CardKind::Playlist,
                title: "…".to_owned(),
                note: Some("20 треков".to_owned()),
                cover: Some("https://…".to_owned()),
                target: Target::Playlist {
                    owner: "1".to_owned(),
                    kind: "3".to_owned(),
                },
            }]),
            key: None,
        };
        assert_eq!(
            value(&view(Section::Playlists, "Плейлисты", None, 1, vec![cards])),
            json!({"type":"view","section":"playlists","title":"Плейлисты","depth":1,
                "loading":false,"groups":[{"title":"Вы собрали","total":12,"cards":[
                {"kind":"playlist","title":"…","note":"20 треков","cover":"https://…",
                "target":{"playlist":{"owner":"1","kind":"3"}}}]}]})
        );
    }
}
