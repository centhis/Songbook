#!/usr/bin/env python3
# Songbook (C) 2022-2026 Sergey Papulov. GPL-3.0-only with additional permission in GOOGLE-PLAY-SERVICES-EXCEPTION.txt.

"""Check speech models, microphone access and diagnostic separation in the actual APKs."""
import hashlib
import os
from pathlib import Path
import subprocess
from zipfile import ZipFile

ROOT = Path(__file__).resolve().parents[1]
SDK = Path(os.environ.get("ANDROID_HOME", Path.home() / "Android/Sdk"))
AAPT = SDK / "build-tools/36.0.0/aapt"
ASSETS = "assets/speech-models/"
MODELS = ("vosk-model-small-ru-0.22.zip", "vosk-model-small-en-us-0.15.zip",
          "vosk-model-small-fr-0.22.zip", "yamnet.tflite", "vocal-head.bin")


def verify(variant):
    folder = ROOT / "app/build/outputs/apk" / variant
    apk, = folder.glob("*.apk")
    diagnostic = variant == "diagnostic"

    def require(condition, reason):
        if not condition:
            raise SystemExit(f"{apk.name}: {reason}")

    def dump(command):
        return subprocess.check_output([AAPT, "dump", command, apk], text=True)

    info = dump("badging")
    require("uses-permission: name='android.permission.RECORD_AUDIO'" in info, "missing microphone permission")
    require(("application-debuggable" in info) == (variant != "release"), "wrong debuggable flag")
    resources = dump("resources")
    require("id/smartScrollBtn" in resources, "missing smart scroll button")
    for resource in ("string/smart_recording", "string/diagnostic_voice", "layout/recording_indicator"):
        require((resource in resources) == diagnostic, f"unexpected packaging of {resource}")

    with ZipFile(apk) as archive:
        dex = b"".join(archive.read(n) for n in archive.namelist() if n.endswith(".dex"))
        for name in ("reader/SmartScroll", "reader/PerformancePosition", "speech/VoiceDetector", "speech/SongAnalyzer"):
            require(f"Lru/centhis/songbook/{name};".encode() in dex, f"missing {name}")
        for marker in (b"Lru/centhis/songbook/DiagnosticApplication;", b"Lru/centhis/songbook/Capture;",
                       b"Lru/centhis/songbook/ScrollPanel;", b"scroll-tests/", b"audio.pcm", b"scroll.csv"):
            require((marker in dex) == diagnostic, f"unexpected packaging of {marker!r}")
        require(b"Lcomparison32/" not in dex, "historical test code in application")
        hashes = {}
        for name in MODELS:
            with archive.open(ASSETS + name) as model:
                hashes[name] = hashlib.file_digest(model, "sha256").hexdigest()
    print(f"{apk.name} OK")
    return hashes


if __name__ == "__main__":
    release = verify("release")
    for build in ("debug", "diagnostic"):
        if verify(build) != release:
            raise SystemExit(f"Offline models differ between {build} and release")
