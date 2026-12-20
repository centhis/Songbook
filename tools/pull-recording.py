#!/usr/bin/env python3
# Songbook (C) 2022-2026 Sergey Papulov. GPL-3.0-only with additional permission in GOOGLE-PLAY-SERVICES-EXCEPTION.txt.

"""Copy the newest finalized diagnostic run from the paired phone outside the repository."""
import os
import re
import subprocess
import wave
from pathlib import Path

os.umask(0o077)
base = "no_backup/scroll-tests"
root = Path.home() / ".local/share/songbook-recordings"


def read(*args):
    return subprocess.check_output(["adb", "exec-out", "run-as", "ru.centhis.songbook.debug", *args])


def pull():
    folders = read("ls", "-1", base).decode().splitlines()
    for name in sorted(folders, reverse=True):
        if not re.fullmatch(r"[0-9]+-(RU|EN|FR)", name):
            continue
        folder = f"{base}/{name}"
        if "complete" not in read("ls", "-1", folder).decode().splitlines():
            continue
        dest = root / name
        if (dest / "complete").exists():
            return dest
        count = int(read("cat", f"{folder}/complete"))
        trace = read("cat", f"{folder}/scroll.csv")
        if len(trace.splitlines()) != count + 1:
            raise ValueError("Incomplete scroll trace")
        dest.mkdir(parents=True, exist_ok=True)
        (dest / "scroll.csv").write_bytes(trace)
        with wave.open(str(dest / "audio.wav"), "wb") as wav:
            wav.setparams((1, 2, 16000, 0, "NONE", ""))
            with subprocess.Popen(["adb", "exec-out", "run-as", "ru.centhis.songbook.debug",
                                   "cat", f"{folder}/audio.pcm"], stdout=subprocess.PIPE) as process:
                while block := process.stdout.read(65536):
                    wav.writeframesraw(block)
                if process.wait() or wav.getnframes() != count * 1600:
                    raise ValueError("Incomplete microphone data")
        (dest / "complete").write_text(str(count))
        return dest
    raise SystemExit("No completed recording")


if __name__ == "__main__":
    print(pull())
