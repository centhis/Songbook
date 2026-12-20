# Songbook (C) 2022-2026 Sergey Papulov. GPL-3.0-only with additional permission in GOOGLE-PLAY-SERVICES-EXCEPTION.txt.

"""Stage and verify a local research corpus. No audio is sent anywhere."""
import argparse
import hashlib
import json
from pathlib import Path
import zipfile

ARCHIVES = {"vocal": "VocalSet.zip", "git": "audio_mono-mic.zip", "uke": "Basic-Chord-Ukulele-Data.zip"}
manifest = json.loads(Path(__file__).with_name("sources.json").read_text())
parser = argparse.ArgumentParser()
parser.add_argument("directory", type=Path)
parser.add_argument("--sources", type=Path, help="Local archives, NUS-48E tree and Freesound previews")
args = parser.parse_args()
args.directory.mkdir(mode=0o700, exist_ok=True, parents=True)

for group, source, name, digest in manifest:
    dest = args.directory / name
    if dest.exists():
        data = dest.read_bytes()
    elif not args.sources:
        raise FileNotFoundError(dest)
    elif group in ARCHIVES:
        with zipfile.ZipFile(args.sources / ARCHIVES[group]) as archive:
            data = archive.read(source)
    else:
        relative = Path(source).name if group == "freesound" else source
        data = (args.sources / relative).read_bytes()
    if hashlib.sha256(data).hexdigest() != digest:
        raise ValueError(f"SHA-256 mismatch for {name}")
    if not dest.exists():
        with dest.open("xb") as out:
            out.write(data)
print(f"Verified {len(manifest)} files")
