# Songbook (C) 2022-2026 Sergey Papulov. GPL-3.0-only with additional permission in GOOGLE-PLAY-SERVICES-EXCEPTION.txt.

"""Generate offline research fixtures. NUS-48E and chord recordings never enter the model or APK."""
import json
import wave

import numpy as np
from train import DATA, RATE, audio, plucked, unit

for performer, name, level in [("KENN", "guitar", -6), ("MCUR", "ukulele", 0),
                               ("JLEE", "guitar2", 0), ("PMAR", "ukulele2", -6)]:
    control = name.endswith("2")
    source = f"{performer}_sing_{11 if control else 10}"
    syllables = json.loads((DATA / f"whisper_align_{source}.json").read_text())["mms_words"]
    track = unit(audio(f"corpus_{source}.wav")[:RATE*44])
    split = int(RATE*(21.8 if control else 22.2))
    rest = RATE*6
    sung = np.concatenate([track[:split], np.zeros(rest), track[split:]])
    if name.startswith("guitar"):
        parts = [audio("g5.wav"), audio("p5.wav")]
    else:
        parts = [plucked([audio(f"u{i}.wav") for i in range(6)], RATE//2),
                 plucked([audio(f"note{i}.mp3") for i in range(2, 12, 3)], RATE//4)]
    half = len(sung)//2
    accompaniment = np.concatenate([unit(np.resize(x, half)) for x in parts])
    mixed = .11*(sung * 10**(level/20) + accompaniment)
    folder = DATA / name
    folder.mkdir(exist_ok=True)
    with wave.open(str(folder / "audio.wav"), "wb") as out:
        out.setparams((1, 2, RATE, 0, "NONE", ""))
        out.writeframes((mixed.clip(-1, 1)*32767).astype("<i2").tobytes())
    words, rows, labels = [], [], []
    for word in syllables:
        start = word["start"]
        if start >= 44:
            break
        shifted = start + (6 if start >= split / RATE else 0)
        line = max(0, int((start - 2.8)/3.2))
        if control:
            line = sum(len(words) >= boundary for boundary in (4, 7, 11, 15, 19, 24, 27, 30, 34, 38, 43, 46, 50, 53))
        top = 400 + line*180
        if not rows or rows[-1][2] != top:
            rows.append([len(words), len(words), top, top+62])
        rows[-1][1] = len(words)
        labels.append([round(shifted*1000), len(words)])
        words.append(word["word"])
    pauses = [[0, 3124 if performer=="KENN" else 3094],
              [21915, 28351] if performer=="KENN" else [22010, 28395]]
    if control:
        pauses = ([[0, 4636], [21644, 28123]] if performer == "JLEE"
                  else [[0, 4513], [21457, 28060]])
    data = dict(language="EN", words=words, lines=rows, document=rows[-1][2]+420,
                height=1260, pauses=pauses, labels=labels)
    (folder / "song.json").write_text(json.dumps(data))
