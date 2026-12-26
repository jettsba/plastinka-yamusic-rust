"""Plastinka для Decky Loader: запускает плеер и связывает его с панелью.

Музыку играет программа `bin/Plastinka deck` (та же, что и в Linux, но без
окна). Здесь только её запуск, последнее состояние и передача команд. Формат
сообщений — `packaging/decky/PROTOCOL.md` в репозитории.

Токен через этот файл не проходит: вход и хранилище паролей — дело программы.
"""

import asyncio
import filecmp
import json
import os
import shutil
import sys
import time

import decky

ENGINE = os.path.join(decky.DECKY_PLUGIN_DIR, "bin", "Plastinka")
SETTINGS = os.path.join(decky.DECKY_PLUGIN_SETTINGS_DIR, "settings.json")
# Очередь, списки замен и прочий кэш плеера (звука там не бывает). Каталог
# свой, чтобы плеер и обычная Plastinka не затирали очередь друг друга.
CACHE = decky.DECKY_PLUGIN_RUNTIME_DIR
# Плеер запускается из копии: файл работающей программы перезаписать нельзя, и
# новая версия плагина не встала бы поверх старой.
COPY = os.path.join(CACHE, "bin", "Plastinka")

# Самая длинная строка плеера: большой список с кнопкой «Показать ещё».
LINE_LIMIT = 8 * 1024 * 1024
# Паузы перед новым запуском, если плеер закрылся сам, секунды.
RESTART_DELAYS = (1, 2, 5, 15, 30)
# Проработал столько секунд — сбой считаем первым, а не повторным.
STABLE_AFTER = 60
# Сколько ждём сеанс пользователя при загрузке приставки.
SESSION_TIMEOUT = 90
# Сколько ждём плеер при выходе. Decky убивает плагин через 5 секунд.
CLOSE_TIMEOUT = 4
# Настройки пишем не на каждое движение ползунка.
SAVE_DELAY = 2

# Что помнит панель: последнее сообщение каждого типа. Остальные (например,
# `toast`) нужны только в момент отправки.
REMEMBERED = ("hello", "screen", "player", "view")


def engine_command() -> list[str]:
    if not os.path.exists(COPY) or not filecmp.cmp(ENGINE, COPY):
        os.makedirs(os.path.dirname(COPY), exist_ok=True)
        draft = f"{COPY}.new"
        shutil.copy2(ENGINE, draft)
        # Распаковка zip не сохраняет право на запуск.
        os.chmod(draft, 0o755)
        os.replace(draft, COPY)
    return [COPY, "deck"]


def session_directory() -> str | None:
    """Каталог сеанса пользователя: в нём PipeWire и шина D-Bus."""
    return f"/run/user/{os.getuid()}" if hasattr(os, "getuid") else None


def engine_environment() -> dict[str, str]:
    """Окружение плеера: как у программы, запущенной самим пользователем."""
    env = dict(os.environ)
    # Decky собран PyInstaller'ом: его библиотеки и сертификаты лежат во
    # временной папке и чужой программе не подходят.
    bundle = getattr(sys, "_MEIPASS", None)
    if bundle:
        env = {name: value for name, value in env.items() if bundle not in value}
    for name in ("LD_LIBRARY_PATH", "LD_PRELOAD"):
        original = env.pop(f"{name}_ORIG", None)
        if original:
            env[name] = original
    # Decky запущен службой root, поэтому сеанса пользователя в окружении нет,
    # а без него не найти ни звук, ни хранилище паролей.
    session = session_directory()
    if session:
        env["XDG_RUNTIME_DIR"] = session
        env["DBUS_SESSION_BUS_ADDRESS"] = f"unix:path={session}/bus"
    env["XDG_CACHE_HOME"] = CACHE
    return env


def read_volume() -> float | None:
    try:
        with open(SETTINGS, encoding="utf-8") as file:
            volume = json.load(file)["volume"]
    except (OSError, ValueError, KeyError, TypeError):
        return None
    return clean_volume(volume)


def write_volume(volume: float) -> None:
    # Через временный файл: выключение приставки не оставит половину настроек.
    draft = f"{SETTINGS}.new"
    try:
        os.makedirs(os.path.dirname(SETTINGS), exist_ok=True)
        with open(draft, "w", encoding="utf-8") as file:
            json.dump({"volume": volume}, file)
        os.replace(draft, SETTINGS)
    except OSError as error:
        decky.logger.warning("Не удалось сохранить громкость: %s", error)


def clean_volume(value) -> float | None:
    if isinstance(value, bool) or not isinstance(value, (int, float)):
        return None
    # Сравнение отсеивает и NaN.
    return float(value) if 0 <= value <= 1 else None


def stop(process) -> None:
    try:
        process.kill()
    except ProcessLookupError:
        pass  # уже завершился


class Plugin:
    def __init__(self):
        self.process = None
        self.closing = False
        # Просьба не ждать срока следующего запуска.
        self.wake = asyncio.Event()
        self.messages = {}
        # Панель пропускает сообщения с номером меньше уже полученного. Отсчёт
        # от часов: после перезапуска плагина номера не начнутся сначала.
        self.number = int(time.time() * 1000)
        self.volume = read_volume()
        self.saving = None

    async def _main(self):
        await self.publish({"type": "screen", "name": "starting"})
        await self.wait_for_session()
        failures = 0
        while not self.closing:
            started = time.monotonic()
            trouble = await self.run_engine()
            if self.closing:
                return
            if time.monotonic() - started > STABLE_AFTER:
                failures = 0
            delay = RESTART_DELAYS[min(failures, len(RESTART_DELAYS) - 1)]
            failures += 1
            decky.logger.error("Плеер остановился: %s", trouble)
            self.wake.clear()
            await self.publish(
                {
                    "type": "screen",
                    "name": "problem",
                    "title": "Плеер остановился",
                    "text": trouble,
                    "retry_in": delay,
                }
            )
            try:
                await asyncio.wait_for(self.wake.wait(), delay)
            except asyncio.TimeoutError:
                pass

    async def _unload(self):
        self.closing = True
        self.wake.set()
        if self.saving is not None:
            self.saving.cancel()
            write_volume(self.volume)
        process = self.process
        if process is None:
            return
        # Конец ввода — просьба закрыться: плеер останавливает звук и
        # отзывает токен, который не удалось сохранить.
        process.stdin.close()
        try:
            await asyncio.wait_for(process.wait(), CLOSE_TIMEOUT)
        except asyncio.TimeoutError:
            decky.logger.warning("Плеер не закрылся сам, завершаю")
            stop(process)

    async def _uninstall(self):
        # Decky вызывает это и при обновлении, поэтому громкость и кэш остаются.
        shutil.rmtree(os.path.dirname(COPY), ignore_errors=True)

    # ------------------------------------------------------- для панели

    async def get_state(self) -> list[dict]:
        """Последние сообщения плеера. `age` — сколько секунд им уже."""
        now = time.monotonic()
        return [
            {"number": number, "age": now - at, "message": message}
            for number, at, message in self.messages.values()
        ]

    async def send(self, command: dict) -> None:
        """Команда панели плееру."""
        if not isinstance(command, dict) or not isinstance(command.get("cmd"), str):
            raise ValueError("Неизвестная команда")
        if command["cmd"] == "volume":
            volume = clean_volume(command.get("value"))
            if volume is None:
                raise ValueError("Неверная громкость")
            self.volume = volume
            self.save_later()
        if self.process is not None:
            await self.write(command)
        elif command["cmd"] == "retry":
            # Плеер не запущен: «Повторить» запускает его, не дожидаясь срока.
            self.wake.set()

    # ---------------------------------------------------------- плеер

    async def wait_for_session(self) -> None:
        """При загрузке приставки Decky стартует раньше сеанса пользователя."""
        session = session_directory()
        if session is None:
            return
        deadline = time.monotonic() + SESSION_TIMEOUT
        while not os.path.exists(f"{session}/bus") and not self.closing:
            if time.monotonic() > deadline:
                decky.logger.warning("Сеанс пользователя не найден: %s", session)
                return
            await asyncio.sleep(1)

    async def run_engine(self) -> str:
        """Запускает плеер и слушает его, пока он работает. Возвращает
        причину остановки."""
        try:
            process = await asyncio.create_subprocess_exec(
                *engine_command(),
                stdin=asyncio.subprocess.PIPE,
                stdout=asyncio.subprocess.PIPE,
                stderr=asyncio.subprocess.PIPE,
                env=engine_environment(),
                limit=LINE_LIMIT,
            )
        except FileNotFoundError:
            return "В плагине нет файла плеера. Установите плагин заново."
        except OSError as error:
            return f"Не удалось запустить плеер: {error}"
        self.process = process
        if self.closing:
            stop(process)
        warnings = asyncio.ensure_future(self.read_warnings(process.stderr))
        try:
            if self.volume is not None:
                await self.write({"cmd": "volume", "value": self.volume})
            await self.read_messages(process.stdout)
        finally:
            self.process = None
            # Вывод закрылся — программа завершается. Не успела — завершаем,
            # чтобы два плеера не играли разом.
            if not self.closing:
                stop(process)
        trouble = f"Программа завершилась с кодом {await process.wait()}."
        last = await warnings
        return f"{trouble} Последнее сообщение: {last}" if last else trouble

    async def read_messages(self, stream) -> None:
        while True:
            try:
                line = await stream.readline()
            except ValueError:
                decky.logger.warning("Слишком длинное сообщение плеера пропущено")
                continue
            if not line:
                return
            try:
                message = json.loads(line)
                known = isinstance(message["type"], str)
            except (ValueError, KeyError, TypeError):
                known = False
            if known:
                await self.publish(message)
            else:
                decky.logger.warning("Непонятное сообщение плеера пропущено")

    async def read_warnings(self, stream) -> str:
        """Пишет предупреждения плеера в журнал плагина. Возвращает последнее."""
        last = ""
        while True:
            try:
                line = await stream.readline()
            except ValueError:
                continue
            if not line:
                return last
            text = line.decode("utf-8", "replace").strip()
            if text:
                last = text
                decky.logger.warning("Плеер: %s", text)

    async def write(self, command: dict) -> None:
        line = json.dumps(command, ensure_ascii=False) + "\n"
        try:
            self.process.stdin.write(line.encode("utf-8"))
            await self.process.stdin.drain()
        except (ConnectionError, RuntimeError):
            # Плеер как раз закрылся: об этом скажет `run_engine`.
            pass

    async def publish(self, message: dict) -> None:
        self.number += 1
        kind = message["type"]
        if kind in REMEMBERED:
            self.messages[kind] = (self.number, time.monotonic(), message)
        if kind == "screen" and message.get("name") != "main":
            # Плеер и список есть только на главном экране.
            self.messages.pop("player", None)
            self.messages.pop("view", None)
        await decky.emit(
            "plastinka", {"number": self.number, "age": 0, "message": message}
        )

    # -------------------------------------------------------- настройки

    def save_later(self) -> None:
        if self.saving is None:
            self.saving = asyncio.ensure_future(self.save())

    async def save(self) -> None:
        await asyncio.sleep(SAVE_DELAY)
        self.saving = None
        write_volume(self.volume)
