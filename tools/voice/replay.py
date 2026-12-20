# Songbook (C) 2022-2026 Sergey Papulov. GPL-3.0-only with additional permission in GOOGLE-PLAY-SERVICES-EXCEPTION.txt.

"""Replay one local PCM16 WAV on the paired test Android. No microphone or cloud access."""
import argparse
import os
import subprocess
import wave
from pathlib import Path

os.umask(0o077)
pkg = "ru.centhis.songbook.debug"
cache = "cache/scroll-replay"
parser = argparse.ArgumentParser()
parser.add_argument("directory", type=Path)
parser.add_argument("--compare32", action="store_true")
args = parser.parse_args()
folder = args.directory


def adb(*cmd, data=None):
    return subprocess.check_output(["adb", *cmd], input=data, timeout=240)


def store(name, data):
    adb("shell", "-T", f"run-as {pkg} sh -c 'cat > {cache}/{name}'", data=data)


with wave.open(str(folder / "audio.wav")) as source:
    if (source.getframerate(), source.getsampwidth(), source.getnchannels()) != (16000, 2, 1):
        raise ValueError("Expected a mono PCM16 WAV at 16000 Hz")
    pcm = source.readframes(source.getnframes())

adb("shell", "run-as", pkg, "mkdir", "-p", cache)
try:
    store("audio.pcm", pcm)
    store("song.json", (folder / "song.json").read_bytes())
    for test, name in [("SongRecognizerTest", "current"), ("Replay32Test", "baseline")]:
        if name == "baseline" and not args.compare32:
            break
        result = adb("shell", "am", "instrument", "-w", "-e", "scrollReplay", "true", "-e", "class",
                     f"ru.centhis.songbook.speech.{test}", pkg+".test/androidx.test.runner.AndroidJUnitRunner")
        print(result.decode(), flush=True)
        if b"OK (1 test)" not in result:
            raise RuntimeError("Replay failed")
        csv = adb("exec-out", "run-as", pkg, "cat", f"{cache}/{name}.csv")
        if len(csv.splitlines()) != 1 + len(pcm)//3200:
            raise ValueError("Incomplete replay")
        (folder / (name + ".csv")).write_bytes(csv)
finally:
    adb("shell", "run-as", pkg, "rm", "-f",
        *(f"{cache}/{n}" for n in ("audio.pcm", "song.json", "baseline.csv", "current.csv")))
