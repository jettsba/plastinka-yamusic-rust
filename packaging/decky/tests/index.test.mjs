// Проверки панели без Steam: крошечная замена React рисует её в дерево, по
// которому можно нажимать.
//
//     node --test packaging/decky/tests/index.test.mjs

import assert from "node:assert/strict";
import { afterEach, beforeEach, mock, test } from "node:test";

// ---------------------------------------------------------- замена React

const Fragment = Symbol("Fragment");
let hooks; // состояние компонента, который рисуется сейчас
let effects; // эффекты, которые запустятся после отрисовки
let components = new Map(); // место в дереве → состояние
let seen;

function createElement(type, props, ...children) {
  assert.ok(type, "Элемент не определён");
  const { key, ...rest } = props ?? {};
  if (children.length) rest.children = children.length === 1 ? children[0] : children;
  return { type, key, props: rest };
}

function hook(create) {
  const index = hooks.next++;
  return (hooks.cells[index] ??= create());
}

const React = {
  createElement,
  Fragment,
  memo: (component) => component,
  useRef: (current) => hook(() => ({ current })),
  useReducer(reduce, initial) {
    const cell = hook(() => ({ value: initial }));
    return [cell.value, (action) => (cell.value = reduce(cell.value, action))];
  },
  useState(initial) {
    const cell = hook(() => ({ value: initial }));
    return [cell.value, (value) => (cell.value = value)];
  },
  useEffect(run, deps) {
    const cell = hook(() => ({}));
    if (cell.deps?.every((value, index) => Object.is(value, deps[index]))) return;
    cell.deps = deps;
    effects.push(() => {
      cell.stop?.();
      cell.stop = run();
    });
  },
};

/** Дерево из готовых элементов: `{ type, props, children }` и строки. */
function draw(node, path) {
  if (Array.isArray(node)) return node.flatMap((child, index) => draw(child, `${path}/${child?.key ?? index}`));
  if (node === null || node === undefined || typeof node === "boolean") return [];
  if (typeof node !== "object") return [String(node)];
  const { type, props } = node;
  if (type === Fragment) return draw(props.children, path);
  if (typeof type === "string") return [{ type, props, children: draw(props.children, `${path}/${type}`) }];
  const place = `${path}/${type.name}:${node.key ?? ""}`;
  hooks = components.get(place) ?? { cells: [], next: 0 };
  hooks.next = 0;
  components.set(place, hooks);
  seen.add(place);
  return draw(type(props), place);
}

/** Рисует панель, пока эффекты что-то меняют, и убирает исчезнувшее. */
function render() {
  let tree;
  do {
    effects = [];
    seen = new Set();
    tree = draw(plugin.content, "");
    for (const [place, { cells }] of components) {
      if (seen.has(place)) continue;
      cells.forEach((cell) => cell.stop?.());
      components.delete(place);
    }
    effects.forEach((run) => run());
  } while (effects.length);
  return tree;
}

/** Закрыли шторку: Decky убирает панель целиком. */
function close() {
  for (const { cells } of components.values()) cells.forEach((cell) => cell.stop?.());
  components = new Map();
}

const text = (node) => (typeof node === "string" ? node : Array.isArray(node) ? node.map(text).join("") : text(node.children));

function* walk(nodes) {
  for (const node of nodes) {
    if (typeof node === "string") continue;
    yield node;
    yield* walk(node.children);
  }
}

const find = (type, name) => {
  const found = [...walk(render())].filter(
    (node) => node.type === type && (node.props["aria-label"] ?? node.props.label ?? text(node)).startsWith(name),
  );
  assert.equal(found.length, 1, `${type} «${name}»: найдено ${found.length}`);
  return found[0].props;
};
const click = (name) => find("button", name).onClick();
const page = () => text(render());

// --------------------------------------------------------- замена Decky

const commands = [];
const toasts = [];
let listener;
let states = [];
const api = {
  call: async (method, command) => {
    if (method === "get_state") return states;
    assert.equal(method, "send");
    commands.push(command);
  },
  addEventListener: (event, callback) => {
    assert.equal(event, "plastinka");
    return (listener = callback);
  },
  removeEventListener: (event, callback) => assert.equal(callback, listener),
  toaster: { toast: (toast) => toasts.push(toast.body) },
};

const host = (type) => (props) => createElement(type, props);
globalThis.window = {
  SP_REACT: React,
  DFL: {
    DialogButton: host("button"),
    Focusable: host("div"),
    Navigation: { NavigateToExternalWeb: () => {} },
    PanelSection: ({ title, children }) => createElement("section", null, title, children),
    PanelSectionRow: host("div"),
    SliderField: host("slider"),
    Spinner: host("spinner"),
    TextField: host("input"),
  },
  __DECKY_SECRET_INTERNALS_DO_NOT_USE_OR_YOU_WILL_BE_FIRED_deckyLoaderAPIInit: { connect: () => api },
};

let number = 1;
const receive = (message, age = 0) => listener({ number: number++, age, message });
const main = { type: "screen", name: "main", account: "Имя Фамилия", saved: true };
const track = { id: "7", title: "Песня", artists: "Певец", duration: 200, explicit: false };
const player = {
  type: "player",
  track,
  playing: true,
  buffering: false,
  position: 10,
  volume: 0.7,
  liked: false,
  shuffle: false,
  repeat: "off",
  wave: false,
  source: "Мне нравится",
};
const home = { type: "view", section: "home", title: "Моя волна", depth: 0, loading: false, groups: [] };
const row = (index, more) => ({ index, id: `${index}`, title: `Трек ${index}`, artists: "Певец", duration: 60, current: false, available: true, explicit: false, ...more });
const liked = { type: "view", section: "liked", title: "Мне нравится", depth: 1, loading: false, groups: [] };

mock.timers.enable({ apis: ["setTimeout", "setInterval"] });
let seconds = 0;
mock.method(performance, "now", () => seconds * 1000);
const pass = (time) => {
  seconds += time;
  mock.timers.tick(time * 1000);
};

const plugin = (await import("../index.js")).default();

beforeEach(() => receive(main));
afterEach(() => {
  close();
  commands.length = 0;
  toasts.length = 0;
});

// ------------------------------------------------------------- проверки

test("вход: код, срок и новая попытка", () => {
  receive({ type: "screen", name: "login", step: "idle", notice: "Войдите заново." });
  assert.match(page(), /Войдите заново/);
  click("Получить код");
  assert.deepEqual(commands, [{ cmd: "login" }]);
  receive({ type: "screen", name: "login", step: "waiting", code: "abcd1234", url: "ya.ru/device", expires_in: 300 }, 10);
  assert.match(page(), /ya\.ru\/device.*abcd1234.*4:50/);
  pass(60);
  assert.match(page(), /3:50/);
  receive({ type: "screen", name: "login", step: "finishing", code: "abcd1234", url: "ya.ru/device" });
  assert.match(page(), /Проверяем вход/);
  receive({ type: "screen", name: "login", step: "expired" });
  assert.match(page(), /Код истёк.*Получить новый код/);
  receive({ type: "screen", name: "login", step: "failed", error: "Нет сети" });
  assert.match(page(), /Нет сети/);
});

test("без Плюса плеера нет", () => {
  receive(player);
  receive(home);
  receive({ type: "screen", name: "paywall", title: "Нужна подписка Плюс", text: "Текст", hint: "Подсказка", checking: false });
  assert.match(page(), /Нужна подписка Плюс/);
  assert.doesNotMatch(page(), /Песня/);
  click("Проверить снова");
  assert.deepEqual(commands, [{ cmd: "retry" }]);
});

test("сбой: обратный отсчёт до новой попытки", () => {
  receive({ type: "screen", name: "problem", title: "Плеер остановился", text: "нет звука", retry_in: 15 });
  assert.match(page(), /нет звука.*через 15 с/);
  pass(5);
  assert.match(page(), /через 10 с/);
  pass(20);
  assert.match(page(), /Повторяем/);
});

test("неизвестный экран не ломает панель", () => {
  receive({ type: "screen", name: "новый" });
  receive({ type: "неизвестно" });
  assert.match(page(), /Запускаем плеер.*не связан с ООО «Яндекс»/);
});

test("кнопки плеера", () => {
  receive(player);
  receive(home);
  assert.match(page(), /Песня.*Певец.*Мне нравится/);
  for (const name of ["Предыдущий", "Пауза", "Следующий", "Нравится", "Перемешать", "Повтор выключен"]) click(name);
  assert.deepEqual(
    commands.map(({ cmd }) => cmd),
    ["previous", "toggle", "next", "like", "shuffle", "repeat"],
  );
  receive({ ...player, wave: true, playing: false });
  click("Не нравится");
  assert.equal(commands.at(-1).cmd, "dislike");
  assert.ok(find("button", "Слушать"));
});

test("время идёт само, пока музыка играет", () => {
  receive(player, 2);
  receive(home);
  assert.ok(find("slider", "0:12 / 3:20"));
  pass(5);
  assert.ok(find("slider", "0:17 / 3:20"));
  receive({ ...player, position: 17, buffering: true });
  pass(5);
  assert.ok(find("slider", "0:17 / 3:20"));
  receive({ ...player, position: 199 });
  pass(30);
  assert.ok(find("slider", "3:20 / 3:20"));
});

test("перемотка уходит один раз, когда ползунок отпустили", () => {
  receive({ ...player, playing: false });
  receive(home);
  for (const value of [15, 20, 25]) {
    find("slider", "0:").onChange(value);
    pass(0.1);
  }
  assert.deepEqual(commands, []);
  assert.ok(find("slider", "0:25"));
  pass(1);
  assert.deepEqual(commands, [{ cmd: "seek", position: 25 }]);
  assert.ok(find("slider", "0:25"));
  // Трек сменился раньше, чем ползунок отпустили: новый не перематываем.
  find("slider", "0:25").onChange(100);
  receive({ ...player, track: { ...track, id: "8" }, position: 0, playing: false });
  assert.ok(find("slider", "0:00"));
  pass(1);
  assert.equal(commands.length, 1);
});

test("громкость уходит сразу, а запоздалые ответы ползунок не дёргают", () => {
  receive(player);
  receive(home);
  find("slider", "Громкость: 70%").onChange(75);
  find("slider", "Громкость: 75%").onChange(80);
  assert.deepEqual(commands, [
    { cmd: "volume", value: 0.75 },
    { cmd: "volume", value: 0.8 },
  ]);
  receive({ ...player, volume: 0.75 });
  assert.ok(find("slider", "Громкость: 80%"));
  receive({ ...player, volume: 0.8 });
  pass(1);
  assert.ok(find("slider", "Громкость: 80%"));
});

test("разделы, списки и «Назад»", () => {
  receive(player);
  receive(home);
  click("Моя волна");
  click("Мне нравится");
  receive({ ...liked, loading: true });
  assert.match(page(), /Загружаем/);
  receive({ ...liked, groups: [{ title: "Треки", total: 3, tracks: [row(0), row(1, { current: true }), row(2, { available: false })] }] });
  click("Трек 0");
  click("Трек 1");
  assert.equal(find("button", "Трек 2").disabled, true);
  click("Вперемешку");
  const back = [...walk(render())].find((node) => node.props.onCancelButton);
  back.props.onCancelButton({ stopPropagation: () => {} });
  assert.deepEqual(commands, [
    { cmd: "wave" },
    { cmd: "section", name: "liked" },
    { cmd: "play", group: 0, index: 0, id: "0" },
    { cmd: "toggle" },
    { cmd: "play_all", group: 0, shuffle: true },
    { cmd: "back" },
  ]);
  assert.doesNotMatch(page(), /Показать ещё/);
  receive({ ...liked, error: "Нет сети" });
  click("Повторить");
  assert.equal(commands.at(-1).cmd, "retry");
  // На главной «B» закрывает плагин сам: своего обработчика быть не должно.
  receive(home);
  assert.ok(![...walk(render())].some((node) => node.props.onCancelButton));
});

test("длинный список догружается с последней строки", () => {
  receive(player);
  receive({ ...liked, groups: [{ title: "Треки", total: 900, tracks: [row(0), row(1)] }] });
  assert.equal(find("button", "Трек 0").onGamepadFocus, undefined);
  find("button", "Трек 1").onGamepadFocus();
  click("Показать ещё");
  assert.deepEqual(commands, [{ cmd: "more" }, { cmd: "more" }]);
  const all = Array.from({ length: 500 }, (_, index) => row(index));
  receive({ ...liked, groups: [{ title: "Треки", total: 900, tracks: all }] });
  assert.doesNotMatch(page(), /Показать ещё/);
});

test("поиск и карточки", () => {
  receive(player);
  receive({ ...liked, section: "search", title: "Поиск" });
  assert.equal(find("button", "Найти").disabled, true);
  find("input", "Трек").onKeyDown({ key: "Enter" });
  find("input", "Трек").onChange({ target: { value: " кино " } });
  find("input", "Трек").onKeyDown({ key: "Enter" });
  assert.deepEqual(commands, [{ cmd: "search", text: "кино" }]);
  const target = { playlist: { owner: "1", kind: "3" } };
  receive({ ...liked, section: "search", title: "Поиск", groups: [{ title: "Плейлисты", total: 1, cards: [{ kind: "playlist", title: "Сборник", note: "20 треков", target }] }] });
  click("Сборник");
  assert.deepEqual(commands.at(-1), { cmd: "open", target });
});

test("фокус переходит в новый раздел, но не при открытии шторки", () => {
  const focused = () => [...walk(render())].some((node) => node.props.autoFocus);
  receive(player);
  receive(liked);
  assert.equal(focused(), false);
  receive({ ...liked, section: "page", depth: 2 });
  assert.equal(focused(), true);
  close();
  assert.equal(focused(), false);
});

test("выход просит подтверждение", () => {
  receive({ ...main, saved: false });
  receive(player);
  receive(home);
  assert.match(page(), /Имя Фамилия.*до перезагрузки/);
  click("Выйти из аккаунта");
  assert.match(page(), /Точно выйти/);
  assert.deepEqual(commands, []);
  pass(5);
  click("Выйти из аккаунта");
  click("Точно выйти?");
  assert.deepEqual(commands, [{ cmd: "logout" }]);
});

test("старое сообщение не затирает новое", () => {
  receive(player);
  receive(home);
  listener({ number: 1, age: 0, message: { ...player, track: { ...track, title: "Старая" } } });
  assert.match(page(), /Песня/);
  receive({ type: "toast", text: "Не удалось" });
  assert.deepEqual(toasts, ["Не удалось"]);
});

test("Decky получает название, значок и способ отключиться", () => {
  assert.equal(plugin.name, "Plastinka");
  assert.ok(plugin.icon && plugin.titleView);
  plugin.onDismount();
});
