# Songbook (C) 2022-2026 Sergey Papulov. GPL-3.0-only with additional permission in GOOGLE-PLAY-SERVICES-EXCEPTION.txt.

"""Generate reproducible offline input variations from one replay, outside the repository."""
import argparse
import os
from pathlib import Path
import shutil

import numpy as np
import soundfile as sf


def variants(x, rate):
    yield "gain-9", x * 10 ** (-9 / 20)
    rng = np.random.default_rng(32)
    frequencies = np.fft.rfftfreq(len(x), 1 / rate)
    # Smooth shelf from 200 Hz to 3500 Hz, then white noise at a known SNR.
    slope = np.interp(np.log2(np.maximum(1, frequencies)), np.log2([200, 3500]), [-.5, .5])
    spectrum = np.fft.rfft(x)
    for tilt in (0, -9, 9, 18, -18):
        filtered = np.fft.irfft(spectrum * 10 ** (slope * tilt / 20), n=len(x))
        level = 0.032
        signal = filtered / (np.sqrt(np.mean(filtered * filtered)) + 1e-9) * level
        for snr in (32, 20):
            noise = rng.normal(size=len(x)) * level * 10 ** (-snr / 20)
            yield f"eq{tilt}n{snr}", signal + noise


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("session", type=Path)
    parser.add_argument("output", type=Path)
    args = parser.parse_args()
    os.umask(0o077)
    audio, sample_rate = sf.read(args.session / "audio.wav")
    if sample_rate != 16000 or audio.ndim != 1 or not audio.any():
        parser.error("Expected non-silent 16 kHz mono input")
    if not (args.session / "song.json").is_file():
        parser.error("Missing song.json")
    args.output.mkdir(parents=True)
    for name, samples in variants(audio, sample_rate):
        folder = args.output / name
        folder.mkdir()
        sf.write(folder / "audio.wav", samples, sample_rate, subtype="PCM_16")
        shutil.copyfile(args.session / "song.json", folder / "song.json")
