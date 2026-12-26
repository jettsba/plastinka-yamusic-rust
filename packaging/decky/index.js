// Панель Plastinka в шторке Steam Deck (плагин Decky Loader).
//
// Обычный модуль без сборки и библиотек: React и готовые элементы Steam лежат
// в глобальных SP_REACT и DFL, их ставит Decky. Музыку играет программа
// `Plastinka deck`, здесь только вид и кнопки: всё состояние приходит
// сообщениями, нажатия уходят командами (packaging/decky/PROTOCOL.md).

const {
  createElement: h,
  Fragment,
  memo,
  useEffect,
  useReducer,
  useRef,
  useState,
} = window.SP_REACT;
const {
  Focusable,
  NavEntryPositionPreferences,
  Navigation,
  PanelSection: Section,
  PanelSectionRow: Row,
  SliderField,
  Spinner,
  TextField,
  staticClasses,
} = window.DFL;
// Decky ищет элементы в коде Steam. Кнопку после обновления Steam он может не
// найти: тогда хватит и области, которую можно нажать.
const Pressable =
  window.DFL.DialogButton ??
  (({ onClick, disabled, ...rest }) => h(Focusable, { ...rest, onActivate: disabled ? undefined : onClick }));

const NAME = "Plastinka";
const DISCLAIMER = "Неофициальный клиент, не связан с ООО «Яндекс»";
const ACCENT = "#fa2d48";
// Больше строк в группе программа не присылает.
const MAX_ROWS = 500;

// ------------------------------------------------------------- состояние

// Живёт вне React: Decky пересоздаёт панель при каждом открытии шторки.
const state = { hello: null, screen: null, player: null, view: null };
const lastNumber = {};
const listeners = new Set();
let api = null;

// Часы стоят, пока приставка спит, — как и музыка.
const now = () => performance.now() / 1000;

function changed() {
  for (const listener of [...listeners]) listener();
}

/** Сообщение плеера. `age` — сколько секунд назад оно пришло в main.py. */
function accept({ number, age, message }) {
  const { type } = message;
  if (type === "toast") {
    api.toaster.toast({ title: NAME, body: message.text });
    return;
  }
  // Ответ get_state мог прийти позже более свежего события.
  if (!(type in state) || number <= (lastNumber[type] ?? 0)) return;
  lastNumber[type] = number;
  state[type] = { ...message, at: now() - age };
  if (type === "screen" && message.name !== "main") {
    state.player = null;
    state.view = null;
  }
  changed();
}

function send(cmd, fields) {
  api.call("send", { cmd, ...fields }).catch((error) => {
    console.error(`[${NAME}] команда ${cmd} не ушла`, error);
  });
}

/** Показать своё движение ползунка, не дожидаясь ответа плеера. */
function patchPlayer(fields) {
  if (!state.player) return;
  state.player = { ...state.player, ...fields };
  changed();
}

function useStore() {
  const [, refresh] = useReducer((count) => count + 1, 0);
  useEffect(() => {
    listeners.add(refresh);
    refresh();
    return () => listeners.delete(refresh);
  }, []);
  return state;
}

/** Перерисовка раз в секунду, пока `active`. */
function useSeconds(active) {
  const [, tick] = useReducer((count) => count + 1, 0);
  useEffect(() => {
    if (!active) return undefined;
    const timer = setInterval(tick, 1000);
    return () => clearInterval(timer);
  }, [active]);
}

/** Сколько секунд осталось от срока, пришедшего в сообщении. */
function useCountdown(seconds, at) {
  useSeconds(seconds !== undefined);
  return seconds === undefined ? 0 : Math.max(0, Math.ceil(seconds - (now() - at)));
}

/**
 * Значение, которое двигают ползунком. Пока двигают и `delay` мс после, на
 * экране оно, а не ответ плеера. Потом (или если шторку закрыли) — `settle`.
 */
function useDraft(delay, settle) {
  const [draft, setDraft] = useState(null);
  const pending = useRef(null);
  const latest = useRef(settle);
  latest.current = settle;
  const finish = () => {
    if (!pending.current) return;
    const { timer, value } = pending.current;
    pending.current = null;
    clearTimeout(timer);
    latest.current(value);
  };
  useEffect(() => finish, []);
  const change = (value) => {
    clearTimeout(pending.current?.timer);
    const timer = setTimeout(() => {
      finish();
      setDraft(null);
    }, delay);
    pending.current = { timer, value };
    setDraft(value);
  };
  return [draft, change];
}

// ---------------------------------------------------------------- рисунки

// Lucide (ISC), лицензия — в файле LICENSE-lucide.txt.
const ICONS = {
  play: { fill: true, paths: ["M5 5a2 2 0 0 1 3.008-1.728l11.997 6.998a2 2 0 0 1 .003 3.458l-12 7A2 2 0 0 1 5 19z"] },
  pause: {
    fill: true,
    paths: [
      "M15 3h3a1 1 0 0 1 1 1v16a1 1 0 0 1-1 1h-3a1 1 0 0 1-1-1V4a1 1 0 0 1 1-1z",
      "M6 3h3a1 1 0 0 1 1 1v16a1 1 0 0 1-1 1H6a1 1 0 0 1-1-1V4a1 1 0 0 1 1-1z",
    ],
  },
  next: {
    fill: true,
    paths: ["M21 4v16", "M6.029 4.285A2 2 0 0 0 3 6v12a2 2 0 0 0 3.029 1.715l9.997-5.998a2 2 0 0 0 .003-3.432z"],
  },
  previous: {
    fill: true,
    paths: ["M17.971 4.285A2 2 0 0 1 21 6v12a2 2 0 0 1-3.029 1.715l-9.997-5.998a2 2 0 0 1-.003-3.432z", "M3 20V4"],
  },
  heart: {
    paths: [
      "M2 9.5a5.5 5.5 0 0 1 9.591-3.676.56.56 0 0 0 .818 0A5.49 5.49 0 0 1 22 9.5c0 2.29-1.5 4-3 5.5l-5.492 5.313a2 2 0 0 1-3 .019L5 15c-1.5-1.5-3-3.2-3-5.5",
    ],
  },
  dislike: {
    paths: [
      "M9 18.12 10 14H4.17a2 2 0 0 1-1.92-2.56l2.33-8A2 2 0 0 1 6.5 2H20a2 2 0 0 1 2 2v8a2 2 0 0 1-2 2h-2.76a2 2 0 0 0-1.79 1.11L12 22a3.13 3.13 0 0 1-3-3.88Z",
      "M17 14V2",
    ],
  },
  shuffle: {
    paths: [
      "m18 14 4 4-4 4",
      "m18 2 4 4-4 4",
      "M2 18h1.973a4 4 0 0 0 3.3-1.7l5.454-8.6a4 4 0 0 1 3.3-1.7H22",
      "M2 6h1.972a4 4 0 0 1 3.6 2.2",
      "M22 18h-6.041a4 4 0 0 1-3.3-1.8l-.359-.45",
    ],
  },
  repeat: {
    paths: ["m17 2 4 4-4 4", "M3 11v-1a4 4 0 0 1 4-4h14", "m7 22-4-4 4-4", "M21 13v1a4 4 0 0 1-4 4H3"],
  },
  repeatOne: {
    paths: ["m17 2 4 4-4 4", "M3 11v-1a4 4 0 0 1 4-4h14", "m7 22-4-4 4-4", "M21 13v1a4 4 0 0 1-4 4H3", "M11 10h1v4"],
  },
  search: { paths: ["m21 21-4.34-4.34", "M3 11a8 8 0 1 0 16 0a8 8 0 1 0-16 0"] },
  back: { paths: ["m15 18-6-6 6-6"] },
  forward: { paths: ["m9 18 6-6-6-6"] },
  wave: { paths: ["M2 13a2 2 0 0 0 2-2V7a2 2 0 0 1 4 0v13a2 2 0 0 0 4 0V4a2 2 0 0 1 4 0v13a2 2 0 0 0 4 0v-4a2 2 0 0 1 2-2"] },
  playlist: { paths: ["M16 5H3", "M11 12H3", "M11 19H3", "M21 16V5", "M15 16a3 3 0 1 0 6 0a3 3 0 1 0-6 0"] },
  album: {
    paths: [
      "M2 12a10 10 0 1 0 20 0a10 10 0 1 0-20 0",
      "M6 12c0-1.7.7-3.2 1.8-4.2",
      "M10 12a2 2 0 1 0 4 0a2 2 0 1 0-4 0",
      "M18 12c0 1.7-.7 3.2-1.8 4.2",
    ],
  },
  artist: { paths: ["M7 8a5 5 0 1 0 10 0a5 5 0 1 0-10 0", "M20 21a8 8 0 0 0-16 0"] },
};

function Icon({ name, size = 20, color = "currentColor", filled }) {
  const { paths, fill } = ICONS[name];
  return h(
    "svg",
    {
      width: size,
      height: size,
      viewBox: "0 0 24 24",
      fill: fill || filled ? "currentColor" : "none",
      stroke: "currentColor",
      strokeWidth: 2,
      strokeLinecap: "round",
      strokeLinejoin: "round",
      style: { display: "block", flexShrink: 0, color },
    },
    paths.map((d) => h("path", { key: d, d })),
  );
}

// ---------------------------------------------------------------- элементы

const oneLine = { overflow: "hidden", textOverflow: "ellipsis", whiteSpace: "nowrap" };
const twoLines = {
  display: "-webkit-box",
  WebkitBoxOrient: "vertical",
  WebkitLineClamp: 2,
  overflow: "hidden",
};

const clock = (seconds) => {
  const whole = Math.max(0, Math.floor(seconds));
  const two = (value) => String(value).padStart(2, "0");
  const [hours, minutes] = [Math.floor(whole / 3600), Math.floor(whole / 60) % 60];
  return hours ? `${hours}:${two(minutes)}:${two(whole % 60)}` : `${minutes}:${two(whole % 60)}`;
};

/** Абзац. `kind`: `strong` — заголовок, `muted` — пояснение, `error` — ошибка. */
function Text({ kind, children }) {
  const style = {
    strong: { fontSize: 17, fontWeight: 700 },
    muted: { fontSize: 12, opacity: 0.65 },
    error: { fontSize: 13, color: "#ff8d9b" },
  }[kind] ?? { fontSize: 14 };
  return h(Row, null, h("div", { style: { padding: "4px 0", lineHeight: 1.35, overflowWrap: "anywhere", ...style } }, children));
}

function Waiting({ children }) {
  return h(
    Row,
    null,
    h(
      "div",
      { style: { display: "flex", alignItems: "center", gap: 10, padding: "8px 0", fontSize: 14 } },
      Spinner && h(Spinner, { style: { width: 20, height: 20, flexShrink: 0 } }),
      children,
    ),
  );
}

/** Кнопка. `hint` — подпись действия «A» внизу экрана Steam. */
function Button({ hint, style, children, ...rest }) {
  return h(
    Pressable,
    {
      ...rest,
      onOKActionDescription: hint,
      style: {
        display: "flex",
        alignItems: "center",
        justifyContent: "center",
        gap: 8,
        minWidth: 0,
        height: 40,
        margin: 0,
        padding: "0 10px",
        borderRadius: 8,
        fontSize: 14,
        ...style,
      },
    },
    children,
  );
}

const WideButton = ({ style, ...rest }) => h(Row, null, h(Button, { ...rest, style: { width: "100%", margin: "4px 0", ...style } }));

/** Ряд кнопок: стрелки влево и вправо ходят между ними. */
function Buttons({ children }) {
  return h(
    Row,
    null,
    h(
      Focusable,
      {
        "flow-children": "horizontal",
        navEntryPreferPosition: NavEntryPositionPreferences?.PREFERRED_CHILD,
        style: { display: "flex", gap: 6, padding: "4px 0" },
      },
      children,
    ),
  );
}

const IconButton = ({ icon, size, active, hint, ...rest }) =>
  h(
    Button,
    { ...rest, hint, "aria-label": hint, style: { flex: 1, padding: 0 } },
    h(Icon, { name: icon, size, color: active ? ACCENT : undefined, filled: active && icon === "heart" }),
  );

function Cover({ url, size, round }) {
  const style = {
    width: size,
    height: size,
    flexShrink: 0,
    borderRadius: round ? size / 2 : 6,
    background: "rgba(255, 255, 255, .1)",
  };
  return url
    ? h("img", { src: url, alt: "", loading: "lazy", referrerPolicy: "no-referrer", style: { ...style, objectFit: "cover" } })
    : h(
        "div",
        { style: { ...style, display: "flex", alignItems: "center", justifyContent: "center" } },
        h(Icon, { name: round ? "artist" : "album", size: size / 2 }),
      );
}

/** Строка списка: слева значок или обложка, две строки текста, справа — `end`. */
function Item({ start, title, note, end, accent, dim, explicit, ...rest }) {
  return h(
    WideButton,
    {
      ...rest,
      style: {
        justifyContent: "flex-start",
        gap: 10,
        height: "auto",
        minHeight: 44,
        margin: "2px 0",
        padding: "6px 10px",
        textAlign: "left",
        lineHeight: 1.3,
        opacity: dim ? 0.45 : 1,
      },
    },
    start,
    h(
      "div",
      { style: { flex: 1, minWidth: 0 } },
      h("div", { style: { ...oneLine, color: accent ? ACCENT : undefined, fontWeight: accent ? 700 : 500 } }, title, explicit && h(Explicit)),
      note && h("div", { style: { ...oneLine, fontSize: 12, opacity: 0.65 } }, note),
    ),
    end && h("div", { style: { fontSize: 12, opacity: 0.65, flexShrink: 0 } }, end),
  );
}

const Explicit = () =>
  h(
    "span",
    { style: { marginLeft: 6, padding: "0 4px", borderRadius: 3, border: "1px solid currentColor", fontSize: 9, opacity: 0.65, verticalAlign: "middle" } },
    "E",
  );

// ------------------------------------------------------------------ плеер

function NowPlaying({ player }) {
  const { track } = player;
  return h(
    Row,
    null,
    h(
      "div",
      { style: { display: "flex", alignItems: "center", gap: 12, padding: "4px 0 8px" } },
      h(Cover, { url: track.cover, size: 76 }),
      h(
        "div",
        { style: { flex: 1, minWidth: 0, lineHeight: 1.3 } },
        h("div", { style: { ...twoLines, fontSize: 16, fontWeight: 700 } }, track.title, track.explicit && h(Explicit)),
        h("div", { style: { ...oneLine, fontSize: 13, opacity: 0.8 } }, track.artists),
        player.source && h("div", { style: { ...oneLine, marginTop: 2, fontSize: 12, opacity: 0.55 } }, player.source),
      ),
    ),
  );
}

function Seek({ player }) {
  const { track } = player;
  const moving = player.playing && !player.buffering;
  useSeconds(moving);
  const [draft, change] = useDraft(400, (position) => {
    // Пока ползунок отпускали, мог начаться следующий трек.
    if (state.player?.track?.id !== track.id) return;
    send("seek", { position });
    patchPlayer({ position, at: now() });
  });
  const played = player.position + (moving ? now() - player.at : 0);
  const position = draft ?? Math.min(played, track.duration);
  return h(
    Row,
    null,
    h(SliderField, {
      label: `${clock(position)} / ${clock(track.duration)}`,
      value: position,
      min: 0,
      max: track.duration,
      step: 5,
      showValue: false,
      bottomSeparator: "none",
      onChange: change,
    }),
  );
}

function Volume({ player }) {
  // Громкость уходит сразу, а ответы плеера догоняют ползунок: ждём их.
  const [draft, change] = useDraft(1000, () => {});
  const percent = draft ?? Math.round(player.volume * 100);
  return h(
    Row,
    null,
    h(SliderField, {
      label: `Громкость: ${percent}%`,
      value: percent,
      min: 0,
      max: 100,
      step: 5,
      showValue: false,
      bottomSeparator: "none",
      onChange: (value) => {
        send("volume", { value: value / 100 });
        change(value);
      },
    }),
  );
}

function Player({ player }) {
  const { track, wave } = player;
  if (!track) {
    return h(
      Section,
      null,
      h(Text, null, "Ничего не играет. Включите «Мою волну» или выберите музыку ниже."),
    );
  }
  return h(
    Section,
    null,
    h(NowPlaying, { player }),
    h(
      Buttons,
      null,
      h(IconButton, { icon: "previous", hint: "Предыдущий", onClick: () => send("previous") }),
      h(IconButton, {
        icon: player.playing ? "pause" : "play",
        size: 24,
        hint: player.playing ? "Пауза" : "Слушать",
        preferredFocus: true,
        onClick: () => send("toggle"),
      }),
      h(IconButton, { icon: "next", hint: "Следующий", onClick: () => send("next") }),
    ),
    track.duration > 0 && h(Seek, { key: track.id, player }),
    h(
      Buttons,
      null,
      h(IconButton, {
        icon: "heart",
        active: player.liked,
        hint: player.liked ? "Убрать из «Мне нравится»" : "Нравится",
        onClick: () => send("like"),
      }),
      wave
        ? h(IconButton, { icon: "dislike", hint: "Не нравится", onClick: () => send("dislike") })
        : h(IconButton, { icon: "shuffle", active: player.shuffle, hint: "Перемешать", onClick: () => send("shuffle") }),
      h(IconButton, {
        icon: player.repeat === "one" ? "repeatOne" : "repeat",
        active: player.repeat !== "off",
        hint: { off: "Повтор выключен", all: "Повтор списка", one: "Повтор трека" }[player.repeat],
        onClick: () => send("repeat"),
      }),
    ),
    h(Volume, { player }),
  );
}

// ------------------------------------------------------------ что послушать

const SECTIONS = [
  ["liked", "heart", "Мне нравится"],
  ["playlists", "playlist", "Плейлисты"],
  ["albums", "album", "Альбомы"],
  ["artists", "artist", "Исполнители"],
  ["search", "search", "Поиск"],
];

function Home({ view, player }) {
  const playing = player?.wave && player.playing;
  return h(
    Section,
    { title: "Слушать" },
    h(Item, {
      start: h(Icon, { name: "wave" }),
      title: "Моя волна",
      note: view.loading ? "Запускаем…" : playing ? "Играет" : undefined,
      accent: playing,
      end: h(Icon, { name: playing ? "pause" : "play", size: 16 }),
      onClick: () => send("wave"),
    }),
    view.error && h(Text, { kind: "error" }, view.error),
    SECTIONS.map(([name, icon, title]) =>
      h(Item, {
        key: name,
        start: h(Icon, { name: icon }),
        title,
        end: h(Icon, { name: "forward", size: 16 }),
        onClick: () => send("section", { name }),
      }),
    ),
  );
}

// Набранное переживает закрытие шторки.
let typed = null;

function SearchField({ last }) {
  const [text, setText] = useState(typed ?? last ?? "");
  const query = text.trim();
  const find = () => query && send("search", { text: query });
  return h(
    Fragment,
    null,
    h(
      Row,
      null,
      h(TextField, {
        label: "Трек, исполнитель, альбом или плейлист",
        value: text,
        onChange: (event) => {
          typed = event.target.value;
          setText(typed);
        },
        onKeyDown: (event) => {
          if (event.key === "Enter") find();
        },
      }),
    ),
    h(WideButton, { onClick: find, disabled: !query }, h(Icon, { name: "search", size: 16 }), "Найти"),
  );
}

/** Есть ли у группы строки, которых программа ещё не прислала. */
const grows = ({ tracks, cards, total }) => (tracks ?? cards).length < Math.min(total, MAX_ROWS);

/** Дошли кнопками до последней строки — следующие появятся под ней. */
const loadMore = (group, position) =>
  grows(group) && position === (group.tracks ?? group.cards).length - 1 ? () => send("more") : undefined;

function Tracks({ group, index, playAll }) {
  return h(
    Fragment,
    null,
    playAll &&
      h(
        Buttons,
        null,
        h(Button, { style: { flex: 1 }, onClick: () => send("play_all", { group: index }) }, h(Icon, { name: "play", size: 14 }), "Слушать"),
        h(
          Button,
          { style: { flex: 1 }, onClick: () => send("play_all", { group: index, shuffle: true }) },
          h(Icon, { name: "shuffle", size: 16 }),
          "Вперемешку",
        ),
      ),
    group.tracks.map((track, position) =>
      h(Item, {
        key: `${track.index}:${track.id}`,
        title: track.title,
        note: track.artists,
        end: track.duration ? clock(track.duration) : undefined,
        accent: track.current,
        dim: !track.available,
        disabled: !track.available,
        explicit: track.explicit,
        hint: "Слушать",
        // Ещё раз по играющему треку — пауза, как в окне программы.
        onClick: () => (track.current ? send("toggle") : send("play", { group: index, index: track.index, id: track.id })),
        onGamepadFocus: loadMore(group, position),
      }),
    ),
  );
}

const Cards = ({ group }) =>
  group.cards.map((card, position) =>
    h(Item, {
      key: JSON.stringify(card.target),
      start: h(Cover, { url: card.cover, size: 40, round: card.kind === "artist" }),
      title: card.title,
      note: card.note,
      end: h(Icon, { name: "forward", size: 16 }),
      hint: "Открыть",
      onClick: () => send("open", { target: card.target }),
      onGamepadFocus: loadMore(group, position),
    }),
  );

// memo: в списке бывают сотни строк, а плеер присылает новое состояние и на
// каждое движение громкости.
const List = memo(function List({ view }) {
  return h(
    Fragment,
    null,
    h(
      Section,
      null,
      h(WideButton, { onClick: () => send("back") }, h(Icon, { name: "back", size: 16 }), "Назад"),
      h(
        Row,
        null,
        h(
          "div",
          { style: { display: "flex", alignItems: "center", gap: 12, padding: "6px 0" } },
          view.cover && h(Cover, { url: view.cover, size: 56 }),
          h(
            "div",
            { style: { flex: 1, minWidth: 0, lineHeight: 1.3 } },
            h("div", { style: { ...twoLines, fontSize: 17, fontWeight: 700 } }, view.title),
            view.note && h("div", { style: { fontSize: 12, opacity: 0.65 } }, view.note),
          ),
        ),
      ),
      view.section === "search" && h(SearchField, { last: view.query }),
      view.loading && h(Waiting, null, "Загружаем…"),
      view.empty && h(Text, { kind: "muted" }, view.empty),
      view.error && h(Text, { kind: "error" }, view.error),
      view.error && h(WideButton, { onClick: () => send("retry") }, "Повторить"),
    ),
    view.groups.map((group, index) =>
      h(
        Section,
        { key: index, title: group.title },
        group.tracks ? h(Tracks, { group, index, playAll: view.section !== "search" }) : h(Cards, { group }),
      ),
    ),
    view.groups.some(grows) && h(Section, null, h(WideButton, { onClick: () => send("more") }, "Показать ещё")),
  );
});

// ------------------------------------------------------------------ экраны

function Logout() {
  // Первое нажатие спрашивает, второе выходит: окно подтверждения открылось бы
  // под игрой.
  const [sure, setSure] = useState(false);
  useEffect(() => {
    if (!sure) return undefined;
    const timer = setTimeout(() => setSure(false), 4000);
    return () => clearTimeout(timer);
  }, [sure]);
  return h(WideButton, { onClick: () => (sure ? send("logout") : setSure(true)) }, sure ? "Точно выйти?" : "Выйти из аккаунта");
}

function Account({ screen }) {
  return h(
    Section,
    { title: "Аккаунт" },
    h(Text, null, screen.account),
    !screen.saved &&
      h(
        Text,
        { kind: "muted" },
        "Вход действует до перезагрузки приставки: хранилище паролей в игровом режиме недоступно, а в файл Plastinka вход не записывает.",
      ),
    h(Logout),
  );
}

function Main({ screen, player, view }) {
  if (!player || !view) return h(Section, null, h(Waiting, null, "Открываем…"));
  const deep = view.depth > 0;
  const back = (event) => {
    event?.stopPropagation?.();
    send("back");
  };
  return h(
    Focusable,
    // «B» в списке возвращает на шаг назад, а не закрывает плагин.
    deep ? { onCancelButton: back, onCancelActionDescription: "Назад" } : {},
    h(Player, { player }),
    h(Place, { key: placeOf(view) }, deep ? h(List, { view }) : h(Home, { view, player })),
    !deep && h(Account, { screen }),
  );
}

const placeOf = (view) => `${view.section}:${view.depth}`;
// Был ли уже показан раздел с тех пор, как открыли шторку.
let settled = false;

/** Новый раздел забирает фокус: строка, которую нажали, с экрана исчезла.
 *  Раздел, с которым шторку открыли, его не трогает — фокус на плеере. */
function Place({ children }) {
  const [autoFocus] = useState(settled);
  useEffect(() => {
    settled = true;
  }, []);
  return h(Focusable, { autoFocus }, children);
}

function Login({ screen }) {
  const left = useCountdown(screen.step === "waiting" ? screen.expires_in : undefined, screen.at);
  if (screen.code && (screen.step === "waiting" || screen.step === "finishing")) {
    const open = () => {
      Navigation.NavigateToExternalWeb(`https://${screen.url}`);
      Navigation.CloseSideMenus?.();
    };
    return h(
      Section,
      { title: "Вход" },
      h(Text, null, "Откройте на телефоне или компьютере"),
      h(Text, { kind: "strong" }, screen.url),
      h(Text, null, "и введите код"),
      h(
        Row,
        null,
        h(
          "div",
          {
            style: {
              padding: "12px 0",
              borderRadius: 8,
              background: "rgba(255, 255, 255, .1)",
              textAlign: "center",
              fontSize: 26,
              fontWeight: 700,
              letterSpacing: 4,
            },
          },
          screen.code,
        ),
      ),
      screen.step === "waiting"
        ? h(Text, { kind: "muted" }, `Ждём подтверждения. Код действует ещё ${clock(left)}.`)
        : h(Waiting, null, "Проверяем вход…"),
      Navigation?.NavigateToExternalWeb && h(WideButton, { onClick: open }, "Открыть страницу здесь"),
    );
  }
  return h(
    Section,
    { title: "Вход" },
    h(Text, null, "Нужен аккаунт с подпиской Яндекс Плюс. Вход подтверждается на странице Яндекса: пароль вводится только там."),
    screen.notice && h(Text, { kind: "muted" }, screen.notice),
    screen.step === "expired" && h(Text, { kind: "error" }, "Код истёк."),
    screen.error && h(Text, { kind: "error" }, screen.error),
    screen.step === "requesting"
      ? h(Waiting, null, "Получаем код…")
      : h(WideButton, { onClick: () => send("login") }, screen.step === "idle" ? "Получить код" : "Получить новый код"),
  );
}

function Paywall({ screen }) {
  return h(
    Section,
    null,
    h(Text, { kind: "strong" }, screen.title),
    h(Text, null, screen.text),
    h(Text, { kind: "muted" }, screen.hint),
    screen.error && h(Text, { kind: "error" }, screen.error),
    h(WideButton, { disabled: screen.checking, onClick: () => send("retry") }, screen.checking ? "Проверяем…" : "Проверить снова"),
    h(Logout),
  );
}

function Problem({ screen }) {
  const left = useCountdown(screen.retry_in, screen.at);
  return h(
    Section,
    null,
    h(Text, { kind: "strong" }, screen.title),
    h(Text, null, screen.text),
    screen.retry_in !== undefined && h(Text, { kind: "muted" }, left ? `Повторим через ${left} с` : "Повторяем…"),
    h(WideButton, { onClick: () => send("retry") }, "Повторить"),
  );
}

function Panel() {
  const { hello, screen, player, view } = useStore();
  useEffect(
    () => () => {
      settled = false;
    },
    [],
  );
  const body = {
    login: () => h(Login, { screen }),
    checking: () => h(Section, null, h(Waiting, null, "Проверяем подписку…")),
    paywall: () => h(Paywall, { screen }),
    problem: () => h(Problem, { screen }),
    main: () => h(Main, { screen, player, view }),
  }[screen?.name];
  return h(
    Fragment,
    null,
    body ? body() : h(Section, null, h(Waiting, null, "Запускаем плеер…")),
    h(Section, null, h(Text, { kind: "muted" }, DISCLAIMER, hello && `. Версия ${hello.version}`)),
  );
}

// ------------------------------------------------------------------ плагин

/** Decky вызывает эту функцию один раз, когда загружает плагин. */
export default function plugin() {
  // То же делает библиотека @decky/api: другого входа в API у Decky нет.
  api = window.__DECKY_SECRET_INTERNALS_DO_NOT_USE_OR_YOU_WILL_BE_FIRED_deckyLoaderAPIInit.connect(1, NAME);
  const listener = api.addEventListener("plastinka", accept);
  api
    .call("get_state")
    .then((messages) => messages.forEach(accept))
    .catch((error) => console.error(`[${NAME}] состояние не получено`, error));
  return {
    name: NAME,
    titleView: h("div", { className: staticClasses?.Title }, NAME),
    content: h(Panel),
    icon: h(Icon, { name: "album", size: "1em" }),
    onDismount: () => api.removeEventListener("plastinka", listener),
  };
}
