"""Собирает zip плагина для Decky Loader из готовой программы для Linux.

    python3 packaging/decky/build.py target/release/Plastinka plastinka-steam-deck.zip

В архиве одна папка `Plastinka` — так его ждёт Decky («Разработчик →
Установить плагин из ZIP-файла»).
"""

import json
import re
import sys
from pathlib import Path
from zipfile import ZIP_DEFLATED, ZipFile, ZipInfo

HERE = Path(__file__).resolve().parent
ROOT = HERE.parent.parent
FOLDER = "Plastinka"

# Что откуда. `package.json` и программа добавляются отдельно.
FILES = {
    "plugin.json": HERE / "plugin.json",
    "main.py": HERE / "main.py",
    "dist/index.js": HERE / "index.js",
    "LICENSE": ROOT / "LICENSE",
    "LICENSE-lucide.txt": ROOT / "assets/icons/LICENSE-lucide.txt",
    "THIRD-PARTY.md": ROOT / "THIRD-PARTY.md",
}


def version() -> str:
    found = re.search(r'^version = "(\d+\.\d+\.\d+)"$', text(ROOT / "Cargo.toml"), re.M)
    if not found:
        sys.exit("Не удалось прочитать версию из Cargo.toml")
    return found[1]


def text(path: Path) -> str:
    """Текст с переводами строк Unix, как бы файл ни лежал на диске."""
    return path.read_text(encoding="utf-8")


def program(path: Path) -> bytes:
    data = path.read_bytes()
    # Заголовок ELF: 64 бита, x86_64. Программа для Windows на приставке не
    # запустится, а заметно это было бы только там.
    if data[:5] != b"\x7fELF\x02" or data[18:20] != b"\x3e\x00":
        sys.exit(f"{path}: нужна программа для Linux x86_64")
    return data


def main() -> None:
    if len(sys.argv) != 3:
        sys.exit(__doc__)
    engine, out = Path(sys.argv[1]), Path(sys.argv[2])
    package = json.loads(text(HERE / "package.json")) | {"version": version()}
    contents = {name: text(path).encode() for name, path in FILES.items()}
    contents["package.json"] = json.dumps(package, ensure_ascii=False, indent=2).encode()
    contents["bin/Plastinka"] = program(engine)
    with ZipFile(out, "w", ZIP_DEFLATED, compresslevel=9) as archive:
        for name, data in sorted(contents.items()):
            # Без времени файлов: из одного и того же выходит один и тот же zip.
            info = ZipInfo(f"{FOLDER}/{name}")
            info.create_system = 3  # Unix: иначе права на файлы не учитываются
            info.external_attr = (0o100755 if name.startswith("bin/") else 0o100644) << 16
            info.compress_type = ZIP_DEFLATED
            archive.writestr(info, data, compresslevel=9)
    print(f"{out}: Plastinka {package['version']}, {out.stat().st_size / 2**20:.1f} МБ")


if __name__ == "__main__":
    main()
