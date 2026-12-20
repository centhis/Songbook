# Songbook (C) 2022-2026 Sergey Papulov. GPL-3.0-only with additional permission in GOOGLE-PLAY-SERVICES-EXCEPTION.txt.

"""Train a three-way linear head on the exact quantized YAMNet layer used by Android."""
import hashlib
import sys
import os
from pathlib import Path

import numpy as np
import soundfile as sf
from ai_edge_litert.interpreter import Interpreter

RATE = 16000
DATA = Path(sys.argv[1])
MODEL = Path(os.environ.get("GRADLE_USER_HOME", Path.home() / ".gradle")) / "caches/songbook-vosk/yamnet.tflite"
RNG = np.random.default_rng(32)


def extractor():
    model = bytearray(MODEL.read_bytes())
    assert hashlib.sha256(model).hexdigest() == "4d8b4a53282dc83ef04e3e7dbc4fbc98082e34e44ed798e16c3a0cdd4c584faf"
    # Subgraph 0 output tensor: pooled features before the AudioSet classification layer.
    assert model[3839120] == 120
    model[3839120] = 115
    net = Interpreter(model_content=bytes(model), num_threads=1)
    net.allocate_tensors()
    assert net.get_output_details()[0]["name"].endswith("layer28/reduce_mean")
    return net


def audio(name):
    x, rate = sf.read(DATA / name, always_2d=True)
    x = x.mean(axis=1)
    return np.interp(np.arange(0, len(x), rate / RATE), np.arange(len(x)), x)


def rms(x):
    return np.sqrt(np.mean(x*x)) + 1e-9


def unit(x):
    return x / rms(x)


def plucked(notes, spacing):
    track = np.zeros(RATE * 16)
    for i, start in enumerate(range(0, len(track), spacing)):
        sample = notes[i % len(notes)]
        segment = track[start:start+len(sample)]
        segment += sample[:len(segment)]
    return track


def examples(split):
    # Split by both performer and accompaniment recording before augmentation.
    people = [range(8), range(8, 10), range(10, 12)][split]
    players = [range(4), [4], [5]][split]
    notes = [audio("note1.ogg" if i == 1 else f"note{i}.mp3") for i in range(split, 12, 3)]
    tracks = []
    for i in players:
        tracks += [audio(f"g{i}.wav"), audio(f"p{i}.wav")]
    tracks.append(plucked(notes, RATE//4))
    # Layer actual plucks in rapid succession for a strum. Real chord recordings
    # from the non-commercial collection are used only in the held-out evaluation.
    chord = sum(np.roll(x[:RATE], j*320) for j, x in enumerate(notes))
    tracks.append(plucked([chord], RATE//2))
    if split == 2:
        tracks.append(plucked([audio(f"u{i}.wav") for i in range(6)], RATE//2))
    for track in tracks:
        for gain in [0.02, 0.13]:
            yield 1, unit(track) * gain
    for person in people:
        yield 2, unit(audio(f"n{person}.wav")) * 0.07
        # VocalSet lacks the selected vibrato take for the third singer.
        for prefix in (["s"] if person == 2 else ["s", "vib"]):
            x = audio(f"{prefix}{person}.wav")
            edges = np.flatnonzero(np.abs(x) > rms(x)*0.3)
            x = unit(x[edges[0]:edges[-1]+1])
            yield 0, x*0.09
            for j, track in enumerate(tracks):
                level = [-12, -6, 0, 6][(person+j+(prefix=="vib")) % 4]
                background = np.resize(np.roll(track, person * RATE), len(x))
                yield 0, (x * 10**(level/20) + unit(background)) * RNG.uniform(.03, .12)
    yield 2, np.zeros(3*RATE)
    for volume in [.0003, .01, .1]:
        noise = RNG.normal(size=RATE*12)
        yield 2, noise*volume
        yield 2, unit(np.convolve(noise, np.ones(32), mode="same")) * volume


def features(net, x):
    frames = np.lib.stride_tricks.sliding_window_view(x, 15600)[::3200]
    for frame in frames:
        net.set_tensor(0, frame.clip(-1, 1).astype("float32"))
        net.invoke()
        embedding = net.get_tensor(115).reshape(-1).astype("float32") + 128
        yield embedding / max(1, np.linalg.norm(embedding))


def dataset(net, split):
    samples = [(f, label) for label, track in examples(split) for f in features(net, track)]
    x, y = map(np.array, zip(*samples))
    print("split", split, "frames", np.bincount(y), flush=True)
    return np.column_stack((x, np.ones(len(x), dtype="float32"))), y


def probabilities(x, weights):
    z = x @ weights
    p = np.exp(z - z.max(axis=1, keepdims=True))
    return p / p.sum(axis=1, keepdims=True)


def fit(x, y):
    weights = np.zeros((x.shape[1], 3), dtype="float32")
    costs = (1 / np.bincount(y)[y]).astype("float32")[:, None] / 3
    labels = np.eye(3, dtype="float32")[y]
    for _ in range(350):
        gradient = x.T @ ((probabilities(x, weights) - labels) * costs)
        weights -= 4 * (gradient + .0005 * weights)
    return weights


def evaluate(x, y, weights, threshold, sustain=None):
    p = probabilities(x, weights)
    vocal = p[:, 0] >= threshold
    if sustain is not None:
        for i in range(1, len(vocal)):
            if vocal[i-1] and p[i, 0] >= sustain:
                vocal[i] = True
    predicted = np.where(vocal, 0, p[:, 1:].argmax(axis=1)+1)
    matrix = np.bincount(y*3 + predicted, minlength=9).reshape(3, 3)
    f1 = 2 * matrix.diagonal() / (matrix.sum(axis=0) + matrix.sum(axis=1))
    return f1.mean(), matrix


if __name__ == "__main__":
    net = extractor()
    weights = fit(*dataset(net, 0))
    validation = dataset(net, 1)
    best = max((evaluate(*validation, weights, t)[0], t) for t in np.arange(.30, .81, .025))
    threshold = round(float(best[1]), 3)
    vocal = probabilities(validation[0], weights)[validation[1] == 0, 0]
    sustain = round(float(max(t for t in np.arange(.25, threshold, .025) if np.mean(vocal >= t) >= .89)), 3)
    print("onset", threshold, "sustain", sustain, "validation", best[0])
    held_out = dataset(net, 2)
    print("test single threshold", evaluate(*held_out, weights, threshold))
    print("test hysteresis", evaluate(*held_out, weights, threshold, sustain))
    weights.astype("<f4").tofile(DATA / "vocal-head.bin")
