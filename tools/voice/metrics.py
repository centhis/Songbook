# Songbook (C) 2022-2026 Sergey Papulov. GPL-3.0-only with additional permission in GOOGLE-PLAY-SERVICES-EXCEPTION.txt.

"""Paired replay measurements. Word and row metrics use only labelled vocal samples."""
import bisect
import csv
import json
import statistics as stats
import sys
from pathlib import Path


def measure(path, song):
    with path.open() as handle:
        rows = list(csv.DictReader(handle))
    t = [int(x["ms"]) for x in rows]
    y = [int(x["scroll"]) for x in rows]
    speed = [float(x["speed"]) for x in rows]
    latency = [int(x["processingUs"])/1000 for x in rows]
    out = dict(matches=sum(bool(x["match"]) for x in rows),
               cpu_pct_core=round(int(rows[-1]["cpuMs"])*100/t[-1], 2),
               mean_ms=round(stats.mean(latency), 2), p95_ms=round(sorted(latency)[int(len(t)*.95)], 2),
               max_ms=max(latency), over_100ms=sum(x>100 for x in latency))
    if "labels" not in song:
        return out
    pauses = song["pauses"]
    labels = song["labels"]
    starts = [x[0] for x in labels]
    height = song["height"]
    centers = {i: (top + bottom)/2 for a,b,top,bottom in song["lines"] for i in range(a, b+1)}
    visible, errors = [], []
    for i, ms in enumerate(t):
        at = bisect.bisect_right(starts, ms)-1
        if at < 0 or any(a <= ms < b for a,b in pauses):
            continue
        word = labels[at][1]
        visible.append(height/3 <= centers[word]-y[i] <= 2*height/3)
        errors.append(abs(float(rows[i]["predicted"])-word))
    out.update(center_pct=round(100*stats.mean(visible), 1), mae_words=round(stats.mean(errors), 2))
    stops = [t[i] for i in range(1,len(t)) if speed[i-1]>0 and speed[i]==0]
    runs = [t[i] for i in range(1,len(t)) if speed[i-1]==0 and speed[i]>0]
    out["false_stops"] = sum(not any(a<=s<b for a,b in pauses) for s in stops)
    out["false_resumes"] = sum(any(a<=s<b for a,b in pauses) for s in runs)
    out["breaks"] = []
    for a,b in pauses:
        if not a:
            continue
        stop = next((s for s in stops if a<=s<b), None)
        resume = next((s for s in runs if b<=s), None)
        scroll = lambda ms: y[max(0, bisect.bisect_right(t, ms)-1)]
        out["breaks"].append(dict(pixels=scroll(b)-scroll(a), after_2s_px=scroll(b)-scroll(min(a+2000,b)),
                                  stop_ms=stop-a if stop else None,
                                  resume_ms=resume-b if resume and stop and speed[bisect.bisect_left(t, b)-1] == 0 else None))
    return out


for arg in sys.argv[1:]:
    directory = Path(arg)
    song = json.loads((directory/"song.json").read_text())
    for name in ["baseline", "current"]:
        source = directory/(name+".csv")
        if source.exists():
            print(directory.name, name, json.dumps(measure(source, song)))
