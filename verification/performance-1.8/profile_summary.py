"""Summarize only complete, unrecovered retail-profile runs; keep rejected receipts for review."""
from pathlib import Path
import gzip
import json
import math

base=Path(__file__).parent
trials={}
excluded={}
for p in sorted(base.glob("profile-*.json")):
    role=p.stem.removeprefix("profile-")
    data=json.loads(p.read_bytes())
    if data["status"]!="pass" or data["javaExit"] or not all(data["checks"].values()):
        excluded[role]=data["status"]
        continue
    trials[role]=data

summary={"included":list(trials),"excluded":excluded,"windows":{}}
rows=["| Pack | Workload | Frames | Mean FPS | p50 ms | p95 ms | p99 ms | >33 ms | Worst ms |",
      "|---|---|---:|---:|---:|---:|---:|---:|---:|"]
for prefix,title in (("A","Control"),("B","DuOS 1.8")):
    names=[k for k in trials if k.startswith(prefix)]
    if not names:continue
    values=[]
    for name in names:
        with gzip.open(base/("profile-"+name+"-frames.json.gz"),"rt") as fp:values.append(json.load(fp))
    summary["windows"][prefix]={}
    for case in values[0]:
        ns=sorted(ns for data in values for ns in data[case])
        ms=[v/1e6 for v in ns]
        duration=sum(ns)/1e9
        n=len(ms)
        stat={"seconds":duration,"frames":n,"fps":n/duration,"maxMs":max(ms),"over33":sum(t>1000/30 for t in ms),
              "over16":sum(t>1000/60 for t in ms)}
        for q in (50,95,99):stat["p%dMs"%q]=ms[math.ceil(q*n/100)-1]
        summary["windows"][prefix][case]=stat
        rows.append(f"| {title} | {case} | {n:,} | {stat['fps']:.1f} | {stat['p50Ms']:.2f} | {stat['p95Ms']:.2f} | {stat['p99Ms']:.2f} | {stat['over33']} | {stat['maxMs']:.1f} |")
(base/"full-pack.json").write_text(json.dumps(summary,indent=2))
(base/"full-pack.md").write_text("# Season 2 profile frame times\n\n"+'\n'.join(rows)+"\n\nIncluded runs: "+", ".join(trials)+". Excluded runs: "+", ".join(excluded)+". Frame percentiles pool individual intervals from the eligible runs.\n")
print('\n'.join(rows))

