"""Проверки main.py с поддельным Decky и поддельным плеером.

    python3 -m unittest discover -s packaging/decky/tests
"""

import asyncio
import importlib.util
import json
import logging
import os
import sys
import tempfile
import types
import unittest
import unittest.mock
from pathlib import Path

HERE = Path(__file__).resolve().parent

# Плеер из теста: отвечает на команды и умеет падать.
ENGINE = """
import json, os, sys

def say(**message):
    sys.stdout.buffer.write((json.dumps(message, ensure_ascii=False) + "\\n").encode())
    sys.stdout.buffer.flush()

say(type="hello", protocol=1, version="1.0.0")
say(type="screen", name="main", account="Имя", saved=True)
say(type="player", playing=False, position=0, volume=0.7)
say(type="view", section="home", depth=0, groups=[])
sys.stdout.buffer.write("не JSON\\n".encode())
sys.stdout.buffer.flush()
for line in sys.stdin.buffer:
    command = json.loads(line)
    if command["cmd"] == "crash":
        sys.stderr.buffer.write("нет звука\\n".encode())
        sys.stderr.buffer.flush()
        sys.exit(3)
    if command["cmd"] == "logout":
        say(type="screen", name="login", step="idle")
    say(type="toast", text=json.dumps(command, ensure_ascii=False))
open(os.environ["XDG_CACHE_HOME"] + ".closed", "w").close()
"""


class PluginTest(unittest.IsolatedAsyncioTestCase):
    async def asyncSetUp(self):
        folder = tempfile.TemporaryDirectory()
        self.addCleanup(folder.cleanup)
        self.folder = Path(folder.name)
        self.events = []

        async def emit(name, envelope):
            self.assertEqual(name, "plastinka")
            self.events.append(envelope)

        logger = logging.getLogger("plugin-test")
        logger.disabled = True
        sys.modules["decky"] = types.SimpleNamespace(
            DECKY_PLUGIN_DIR=str(self.folder),
            DECKY_PLUGIN_SETTINGS_DIR=str(self.folder / "settings"),
            DECKY_PLUGIN_RUNTIME_DIR=str(self.folder / "data"),
            logger=logger,
            emit=emit,
        )
        spec = importlib.util.spec_from_file_location("plugin_main", HERE.parent / "main.py")
        self.main = importlib.util.module_from_spec(spec)
        spec.loader.exec_module(self.main)
        script = self.folder / "engine.py"
        script.write_text(ENGINE, encoding="utf-8")
        self.engine_command = self.main.engine_command
        self.main.engine_command = lambda: [sys.executable, "-I", str(script)]
        # Сеанса пользователя на сборочной машине может не быть.
        self.main.session_directory = lambda: None
        self.plugins = []

    async def asyncTearDown(self):
        for plugin, runner in self.plugins:
            await plugin._unload()
            await asyncio.wait_for(runner, 10)

    def start(self):
        plugin = self.main.Plugin()
        self.plugins.append((plugin, asyncio.ensure_future(plugin._main())))
        return plugin

    async def until(self, found):
        """Ждёт сообщение, для которого `found` истинно, и возвращает его."""
        for _ in range(1000):
            for envelope in self.events:
                if found(envelope["message"]):
                    return envelope["message"]
            await asyncio.sleep(0.01)
        self.fail(f"Сообщение не пришло, есть: {self.events}")

    async def test_state_keeps_the_last_message_of_each_type(self):
        plugin = self.start()
        await self.until(lambda message: message["type"] == "view")
        state = await plugin.get_state()
        kinds = [item["message"]["type"] for item in state]
        self.assertEqual(sorted(kinds), ["hello", "player", "screen", "view"])
        self.assertTrue(all(0 <= item["age"] < 5 for item in state))
        numbers = [envelope["number"] for envelope in self.events]
        self.assertEqual(numbers, sorted(set(numbers)))

    async def test_commands_reach_the_player_and_broken_lines_do_not_stop_it(self):
        plugin = self.start()
        await self.until(lambda message: message["type"] == "view")
        await plugin.send({"cmd": "search", "text": "Ёлка\nи снег"})
        toast = await self.until(lambda message: message["type"] == "toast")
        self.assertEqual(json.loads(toast["text"]), {"cmd": "search", "text": "Ёлка\nи снег"})
        for wrong in (None, [], {}, {"cmd": 1}, {"cmd": "volume"}, {"cmd": "volume", "value": 7}):
            with self.assertRaises(ValueError):
                await plugin.send(wrong)

    async def test_leaving_the_main_screen_forgets_the_player(self):
        plugin = self.start()
        await self.until(lambda message: message["type"] == "view")
        await plugin.send({"cmd": "logout"})
        await self.until(lambda message: message.get("step") == "idle")
        kinds = {item["message"]["type"] for item in await plugin.get_state()}
        self.assertEqual(kinds, {"hello", "screen"})

    async def test_volume_survives_a_restart(self):
        self.main.SAVE_DELAY = 0
        plugin = self.start()
        await self.until(lambda message: message["type"] == "view")
        await plugin.send({"cmd": "volume", "value": 0.35})
        await self.until(lambda message: message["type"] == "toast")
        await plugin._unload()
        self.events.clear()
        self.start()
        toast = await self.until(lambda message: message["type"] == "toast")
        self.assertEqual(json.loads(toast["text"]), {"cmd": "volume", "value": 0.35})

    async def test_a_crashed_player_is_started_again(self):
        self.main.RESTART_DELAYS = (30,)
        plugin = self.start()
        await self.until(lambda message: message["type"] == "view")
        await plugin.send({"cmd": "crash"})
        problem = await self.until(lambda message: message.get("name") == "problem")
        self.assertEqual(problem["text"], "Программа завершилась с кодом 3. Последнее сообщение: нет звука")
        self.assertEqual(problem["retry_in"], 30)
        self.events.clear()
        # Команда без плеера не мешает, а «Повторить» не ждёт полминуты.
        await plugin.send({"cmd": "toggle"})
        await plugin.send({"cmd": "retry"})
        await self.until(lambda message: message["type"] == "view")

    async def test_unload_lets_the_player_finish(self):
        plugin = self.start()
        await self.until(lambda message: message["type"] == "view")
        await plugin._unload()
        self.assertTrue((self.folder / "data.closed").exists())

    async def test_the_player_runs_from_a_copy_that_follows_the_plugin(self):
        engine = Path(self.main.ENGINE)
        engine.parent.mkdir()
        for version in (b"old", b"new version"):
            engine.write_bytes(version)
            for _ in range(2):
                copy, command = self.engine_command()
                self.assertEqual((Path(copy).read_bytes(), command), (version, "deck"))
        self.assertNotEqual(Path(copy), engine)
        self.assertTrue(os.access(copy, os.X_OK))
        await self.main.Plugin()._uninstall()
        self.assertFalse(Path(copy).exists())

    async def test_missing_program_is_explained(self):
        self.main.engine_command = self.engine_command
        self.start()
        problem = await self.until(lambda message: message.get("name") == "problem")
        self.assertIn("Установите плагин заново", problem["text"])

    async def test_environment_has_nothing_of_the_loader(self):
        bundle = str(self.folder / "_MEI1")
        environ = {
            "HOME": "/home/deck",
            "LD_LIBRARY_PATH": bundle,
            "LD_LIBRARY_PATH_ORIG": "/opt/lib",
            "SSL_CERT_FILE": f"{bundle}/certifi/cacert.pem",
        }
        self.main.session_directory = lambda: "/run/user/1000"
        with (
            unittest.mock.patch.dict(self.main.os.environ, environ, clear=True),
            unittest.mock.patch.object(self.main.sys, "_MEIPASS", bundle, create=True),
        ):
            env = self.main.engine_environment()
        self.assertEqual(
            {name.upper(): value for name, value in env.items()},
            {
                "HOME": "/home/deck",
                "LD_LIBRARY_PATH": "/opt/lib",
                "XDG_RUNTIME_DIR": "/run/user/1000",
                "DBUS_SESSION_BUS_ADDRESS": "unix:path=/run/user/1000/bus",
                "XDG_CACHE_HOME": str(self.folder / "data"),
            },
        )


if __name__ == "__main__":
    unittest.main()
