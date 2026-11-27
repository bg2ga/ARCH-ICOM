#!/usr/bin/env python3
import hashlib
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
ENTRIES = [ROOT / "app/src", ROOT / "gradle"]
FILES = [
    ROOT / "build.gradle.kts", ROOT / "settings.gradle.kts", ROOT / "gradle.properties",
    ROOT / "app/build.gradle.kts", ROOT / "tools", ROOT / "build-advanced.sh",
    ROOT / "README.md", ROOT / "LICENSE", ROOT / "THIRD_PARTY_NOTICES.md",
    ROOT / "release-notes-2.6.2.md",
]

def files():
    for entry in ENTRIES + FILES:
        if entry.is_dir():
            yield from (p for p in entry.rglob("*") if p.is_file())
        elif entry.is_file():
            yield entry

rows=[]
for path in sorted(set(files()), key=lambda p: p.relative_to(ROOT).as_posix()):
    rows.append(f"{hashlib.sha256(path.read_bytes()).hexdigest()}  {path.relative_to(ROOT).as_posix()}\n")
print(hashlib.sha256("".join(rows).encode()).hexdigest())
