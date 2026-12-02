"""Summarize asynchronous OpenGL frame timestamps and client frame cadence from FrameBench."""
import argparse
import csv
import gzip
import json
from pathlib import Path
import shutil
import statistics


def pct(values, p):
    ordered=sorted(values)
    i=(len(ordered)-1)*p
    lo=int(i)
    return ordered[lo]+(ordered[min(lo+1,len(ordered)-1)]-ordered[lo])*(i-lo)


def stats(rows):
    wall=[int(r['wall_ns'])/1e6 for r in rows]
    gpu=[int(r['gpu_ns'])/1e6 for r in rows if int(r['gpu_ns'])>0]
    def measures(arr):
        return {'p50':round(pct(arr,.50),3),'p95':round(pct(arr,.95),3),'p99':round(pct(arr,.99),3),'max':round(max(arr),3)}
    return {'frames':len(rows),'seconds':round(sum(wall)/1000,3),'fps':round(1000/statistics.mean(wall),2),'wall_ms':measures(wall),'gpu_ms':measures(gpu),'gpu_queries':len(gpu),'wall_over_16_67ms':sum(x>1000/60 for x in wall),'wall_over_33_33ms':sum(x>1000/30 for x in wall)}


def main():
    parser=argparse.ArgumentParser(description=__doc__);parser.add_argument('out',type=Path);parser.add_argument('runs',type=Path,nargs='+');args=parser.parse_args()
    runs=args.runs;out=args.out;out.mkdir(exist_ok=True,parents=True)
    rows=[]
    for run in runs:
        assert (run/'game/result.txt').read_text()=='PASS'
        rows.extend(csv.DictReader((run/'game/frames.csv').open(encoding='utf-8')))
    result={}
    for key in dict.fromkeys(r['scenario'] for r in rows):
        subset=[r for r in rows if r['scenario']==key];entry=stats(subset); result[key]=entry
        exposure=[r for r in subset if r['exposure']=='1']
        if exposure:
            entry['exposure']=stats(exposure)
            entry['exposure']['wall_samples_ms']=[round(int(r['wall_ns'])/1e6,3) for r in exposure]
        if entry['frames'] < 100:raise ValueError(f'Too few actual frames for {key}')
    (out/'frames.json').write_text(json.dumps(result,indent=2)+'\n')
    with gzip.open(out/'frames.csv.gz','wt',newline='',encoding='utf-8') as dst:
        writer=csv.DictWriter(dst,fieldnames=['scenario','wall_ns','gpu_ns','exposure']);writer.writeheader();writer.writerows(rows)
    (out/'client-evidence.txt').write_text('\n'.join((run/'game/evidence.txt').read_text() for run in runs),encoding='utf-8')
    uploads=[r for run in runs for r in json.loads((run/'exposures.json').read_text())];(out/'camera-uploads.json').write_text(json.dumps(uploads,indent=2)+'\n')
    table=['| Resolution | Scenario | Frames | FPS | Frame p50 / p95 / p99, ms | GPU p50 / p95 / p99, ms |','|---|---|---:|---:|---:|---:|']
    names={'gameplay_start':'Gameplay, opening control','gameplay_end':'Gameplay, closing control','home':'Phone Home','phone_finder':'Phone viewfinder','phone_shutter':'Phone, eight shutter presses','physical_finder':'Physical viewfinder','physical_shutter':'Physical, eight shutter presses','global_rich':'Global chat, rich history','gallery_scroll':'Gallery scroll','quack_scroll':'Quack feed scroll','social_scroll':'DuSocial group scroll'}
    def pp(d):return ' / '.join(f'{d[k]:.2f}' for k in ('p50','p95','p99'))
    for key,r in result.items():
        size,name=key.split('/');table.append(f"| {size.replace('x',' × ')} | {names[name]} | {r['frames']:,} | {r['fps']:.1f} | {pp(r['wall_ms'])} | {pp(r['gpu_ms'])} |")
    (out/'tables.md').write_text('\n'.join(table)+'\n',encoding='utf-8')
    print('\n'.join(table))

if __name__=='__main__':main()
