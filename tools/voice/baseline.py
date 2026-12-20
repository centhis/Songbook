# Songbook (C) 2022-2026 Sergey Papulov. GPL-3.0-only with additional permission in GOOGLE-PLAY-SERVICES-EXCEPTION.txt.

"""Prepare an isolated comparison test. No historical algorithm is shipped in Songbook."""
from pathlib import Path
import subprocess

root = Path(__file__).resolve().parents[2]
dest = root / "app/build/comparison32"
dest.mkdir(exist_ok=True, parents=True)
for name in ["LyricTempo", "PerformancePosition", "LyricsTracker", "BassCut", "VocalSignal",
             "VoiceDetector", "SongRecognizer"]:
    is_app = name in ("VoiceDetector", "SongRecognizer")
    module, area = ("app", "speech") if is_app else ("music", "reader")
    path = f"{module}/src/main/kotlin/ru/centhis/songbook/{area}/{name}.kt"
    src = subprocess.check_output(["git", "show", f"5ff0875d97674ea1230b429faee1745abdb2d2fd:{path}"],
                                  cwd=root, text=True)
    src = src.replace("ru.centhis.songbook.", "comparison32.")
    if name == "VoiceDetector":
        # The current packaged model exposes layer 28. Restore the original output for build 32.
        src = src.replace("FileChannel.MapMode.READ_ONLY, fd.startOffset, fd.declaredLength)",
                          "FileChannel.MapMode.READ_ONLY, fd.startOffset, fd.declaredLength).let { original -> "
                          "ByteBuffer.allocateDirect(original.capacity()).apply { put(original); "
                          "put(3_839_120, 120.toByte()); rewind() } }")
    (dest / (name + ".kt")).write_text(src)
(dest / "Replay32Test.kt").write_text(Path(__file__).with_name("Replay32Test.kt").read_text())
