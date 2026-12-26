# Протокол плеера плагина

Плагин состоит из трёх частей:

1. `bin/Plastinka deck` — та же программа, что и в Linux, но без окна. Она
   входит в аккаунт, проверяет Плюс и играет музыку.
2. `main.py` — запускает её, хранит последнее состояние и передаёт его панели.
3. `index.js` — панель в шторке Steam Deck.

Программа и `main.py` общаются строками: одна строка — один объект JSON в
UTF-8. Из stdout идут сообщения (поле `type`), в stdin — команды (поле `cmd`).
Конец stdin означает «завершиться». В stderr идут только предупреждения, без
токена и адресов звука.

## Сообщения программы

Раздел присылается целиком, когда в нём что-то изменилось. Последнее сообщение
каждого типа и есть состояние. Полей со значением «нет» в сообщении не бывает.

### `hello`

Первая строка после запуска.

```json
{"type":"hello","protocol":1,"version":"1.0.3"}
```

### `screen` — что на экране

```json
{"type":"screen","name":"starting"}
{"type":"screen","name":"login","step":"idle","notice":"Вход больше не действует. Войдите заново."}
{"type":"screen","name":"login","step":"requesting"}
{"type":"screen","name":"login","step":"waiting","code":"abcd1234","url":"ya.ru/device","expires_in":300}
{"type":"screen","name":"login","step":"finishing","code":"abcd1234","url":"ya.ru/device"}
{"type":"screen","name":"login","step":"expired"}
{"type":"screen","name":"login","step":"failed","error":"…"}
{"type":"screen","name":"checking"}
{"type":"screen","name":"paywall","title":"Нужна подписка Плюс","text":"…","hint":"…","checking":false,"error":"…"}
{"type":"screen","name":"problem","title":"Нет подключения к интернету","text":"…","retry_in":10}
{"type":"screen","name":"main","account":"Имя","saved":true}
```

- Код входа запрашивается только командой `login`: программа стартует вместе с
  системой, и код, полученный заранее, успел бы истечь.
- `expires_in` и `retry_in` — секунды на момент отправки, дальше панель считает
  сама.
- `saved: false` — вход живёт только в памяти: хранилище паролей в игровом
  режиме недоступно, а в файл токен не пишется.
- `player` и `view` приходят только на экране `main`.

### `player` — плеер

```json
{"type":"player","track":{"id":"1","title":"…","artists":"…","cover":"https://…","duration":215.3,"explicit":true},
 "playing":true,"buffering":false,"position":12.4,"volume":0.7,"liked":false,
 "shuffle":false,"repeat":"off","wave":true,"source":"Моя волна"}
```

- Без `track` ничего не выбрано.
- `position` — секунды на момент отправки. Пока `playing` и не `buffering`,
  панель ведёт время сама. Если она разошлась бы с настоящей больше чем на
  секунду (перемотка, пауза сети), программа пришлёт новую.
- `volume` — от 0 до 1. `repeat` — `off`, `all` или `one`.
- `wave` — играет «Моя волна»: есть «Не нравится», нет перемешивания, повтор
  бывает только `off` и `one`.

### `view` — список под плеером

```json
{"type":"view","section":"home","title":"Моя волна","depth":0,"loading":false,"groups":[]}
{"type":"view","section":"liked","title":"Мне нравится","note":"532 трека","depth":1,"loading":false,
 "groups":[{"title":"Треки","total":532,"tracks":[
   {"index":0,"id":"1","title":"…","artists":"…","duration":215.3,"current":false,"available":true,"explicit":false}]}]}
{"type":"view","section":"playlists","title":"Плейлисты","depth":1,"loading":false,
 "groups":[{"title":"Вы собрали","total":12,"cards":[
   {"kind":"playlist","title":"…","note":"20 треков","cover":"https://…","target":{"playlist":{"owner":"1","kind":"3"}}}]}]}
```

- `section` — `home`, `liked`, `playlists`, `albums`, `artists`, `search` или
  `page` (альбом, исполнитель, плейлист).
- `depth` больше нуля — есть куда вернуться командой `back`.
- `loading` — данные загружаются, `error` — не загрузились (поможет `retry`),
  `note` — подпись под заголовком, `empty` — что написать, если групп нет,
  `cover` — обложка страницы, `query` — запрос поиска.
- В группе либо `tracks`, либо `cards`. Присылается не больше 50 строк на
  группу, `total` — сколько их всего. Команда `more` добавляет ещё по 50, всего
  не больше 500: дальше список играет целиком, но на панели не виден.
- `target` — `{"album":"id"}`, `{"artist":"id"}` или
  `{"playlist":{"owner":"…","kind":"…"}}`: значение для команды `open`.

### `toast` — короткое сообщение

```json
{"type":"toast","text":"Не удалось поставить «Нравится»: …"}
```

## Команды

| Команда | Что делает |
|---|---|
| `{"cmd":"login"}` | Получить код входа (экран `login`: `idle`, `expired`, `failed`) |
| `{"cmd":"retry"}` | Повторить: на экране `problem` и `paywall` или загрузку списка с ошибкой |
| `{"cmd":"logout"}` | Выйти из аккаунта: удалить и отозвать токен |
| `{"cmd":"toggle"}`, `next`, `previous` | Пауза, следующий, предыдущий. Без трека `toggle` запускает «Мою волну» |
| `{"cmd":"seek","position":61.5}` | Перемотка, секунды |
| `{"cmd":"volume","value":0.5}` | Громкость. До входа запоминается |
| `{"cmd":"like"}`, `dislike` | «Нравится» (ещё раз — снять), «Не нравится» (только в волне) |
| `{"cmd":"shuffle"}`, `repeat` | Перемешивание, повтор по кругу |
| `{"cmd":"wave"}` | «Моя волна»; если она уже играет или на паузе — как `toggle` |
| `{"cmd":"section","name":"liked"}` | Открыть раздел: `home`, `liked`, `playlists`, `albums`, `artists`, `search` |
| `{"cmd":"open","target":{"album":"1"},"play":false}` | Открыть карточку, с `play` — сразу играть |
| `{"cmd":"back"}` | Назад |
| `{"cmd":"search","text":"…"}` | Искать |
| `{"cmd":"play","group":0,"index":5,"id":"1"}` | Играть трек группы. `id` нужен на случай, если список успел измениться |
| `{"cmd":"play_all","group":0,"shuffle":false}` | Играть всю группу, с `shuffle` — вперемешку |
| `{"cmd":"more"}` | Показать ещё 50 строк в каждой группе (до 500) |

Ответов у команд нет: результат виден по новому состоянию. Неизвестную команду
и испорченную строку программа пропускает.

## Панель и `main.py`

`main.py` передаёт панели те же сообщения событием Decky `plastinka`, а методом
`get_state()` — последнее сообщение каждого типа, кроме `toast`. Обёртка одна:

```json
{"number":1766730000001,"age":0.4,"message":{"type":"player","position":12.4}}
```

- `number` растёт. Порядок событий Decky не обещает, поэтому сообщение с номером
  меньше уже полученного панель пропускает.
- `age` — сколько секунд сообщению: на столько сдвигаются позиция и отсчёты.

Метод `send(command)` передаёт программе команду из таблицы выше. Громкость
`main.py` запоминает и отдаёт программе при запуске.

Если программа закрылась сама, `main.py` показывает экран `problem` и запускает
её снова через 1, 2, 5, 15, 30 секунд. Команда `retry` не ждёт этого срока.

## Проверка без аккаунта

Отладочная сборка принимает те же тестовые хуки, что и окно
([docs/BUILDING.md](../../docs/BUILDING.md)):

```bash
PLASTINKA_KEYRING_SERVICE=plastinka-test PLASTINKA_TEST_TOKEN=fake-token-for-tests \
PLASTINKA_TEST_STATUS=plus PLASTINKA_TEST_LIKES=sample PLASTINKA_TEST_CATALOG=sample \
PLASTINKA_TEST_ROTOR=endless PLASTINKA_TEST_STREAM=silence cargo run -- deck
```
