"""Run the frozen release in a new private game directory using an offline retail launcher template."""
import argparse
import hashlib
import json
import os
from pathlib import Path
import shutil
import subprocess
import sys
import tempfile
import zipfile

ROOT = Path(__file__).resolve().parents[4]
HARNESS = Path(__file__).resolve().parent
RELEASE = ROOT/'outputs/dusmp-phone-releases/1.8.0-r1/server/neoforge/mods/dusmp-phone-1.21.1-1.8.0.jar'
DIGEST = '6ce95f270038aff1af0337826d5983007786ff53f715947b77e1bf1960019388'
PLAYER = '55025cb7-79d4-3f5e-90a9-30c265263d46'


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('template', type=Path, help='existing private retail QA launcher with game.args, cam-javac.args and game/mods')
    parser.add_argument('--java', type=Path, default=Path('C:/Program Files/Java/jdk-21.0.12.1/bin'))
    parser.add_argument('--compile-only', action='store_true')
    parser.add_argument('--camera-only', action='store_true')
    parser.add_argument('--width',type=int,choices=(1280,1920),default=1280)
    parser.add_argument('--output', type=Path)
    args = parser.parse_args()
    root = args.output or Path(tempfile.mkdtemp(prefix='dusmp-retail-frames-'))
    root.mkdir(exist_ok=True)
    game = root/'game'
    mods = game/'mods'; mods.mkdir(parents=True, exist_ok=True)
    old = args.template/'game'
    assert hashlib.sha256(RELEASE.read_bytes()).hexdigest() == DIGEST
    print('private output',root,flush=True)
    for path in (old/'mods').glob('*.jar'):
        if path.name not in {'duos-compact-hats-fixture.jar','dusmp-phone.jar'}:
            shutil.copy2(path,mods/path.name)
    shutil.copy2(RELEASE,mods/RELEASE.name)
    options = dict(x.split(':',1) for x in (old/'options.txt').read_text().splitlines() if ':' in x)
    options.update(renderDistance='10',simulationDistance='6',graphicsMode='1',maxFps='260',enableVsync='false',guiScale='3',pauseOnLostFocus='false',ao='true',cloudStatus='true')
    (game/'options.txt').write_text(''.join(f'{k}:{v}\n' for k,v in options.items()),encoding='utf-8')
    lines=(args.template/'cam-javac.args').read_text().splitlines()[:7];classes=root/'qa-classes';classes.mkdir(exist_ok=True)
    lines[4]='"'+classes.as_posix()+'"';lines[6]='"'+RELEASE.as_posix()+';'+lines[6][1:]
    lines+=['"'+p.as_posix()+'"' for p in HARNESS.glob('*.java')];compile_args=root/'compile.args';compile_args.write_text('\n'.join(lines))
    subprocess.run([args.java/'javac','@'+str(compile_args)],check=True)
    with zipfile.ZipFile(old/'mods/duos-compact-hats-fixture.jar') as original,zipfile.ZipFile(mods/'qa-frame-probe.jar','w') as new:
        for entry in original.namelist():
            if entry.startswith('META-INF/') and not entry.endswith('/'):
                new.writestr(entry,original.read(entry))
        for path in classes.rglob('*.class'):
            new.write(path,path.relative_to(classes).as_posix())
    if args.compile_only:
        return
    sys.path.insert(0,str(ROOT/'dusmp-phone/verification/camera-viewfinder'))
    os.chdir(ROOT)
    from camera_gate import GalleryGate
    out=[]
    class Gate(GalleryGate):
        def request(self,who,name,q):
            val=super().request(who,name,q)
            if q.get('action')=='upload' and q.get('title')=='Camera photo':
                out.append((val['asset'],self.exposures[-1][1],len(q['data'])))
            return val
    gate=Gate(game)
    try:
        if not args.camera_only:
            from bench_chat_seed import seed
            seed(gate,PLAYER,'DuLocalQA')
        # Original QA contains dummy identity/token only, no user session.
        text=(args.template/'game.args').read_text().replace(old.as_posix(),game.as_posix()).replace('"-Xmx1500m"','"-Xmx4g"').replace('"-XX:ActiveProcessorCount=2"','"-XX:ActiveProcessorCount=8"')
        text='"-Dduos.bench.width='+str(args.width)+'"\n'+text.replace('"--width"\n"640"','"--width"\n"'+str(args.width)+'"').replace('"--height"\n"480"','"--height"\n"'+str(1080 if args.width==1920 else 720)+'"')
        if args.camera_only:
            text='"-Dduos.bench.cameraOnly=true"\n'+text
        cmd=root/'game.args';cmd.write_text(text)
        with (root/'client.log').open('wb') as log:
            result=subprocess.run([args.java/'java','@'+str(cmd)],cwd=game,stdout=log,stderr=subprocess.STDOUT,timeout=575)
        print('JVM',result.returncode,'result', (game/'result.txt').read_text() if (game/'result.txt').exists() else 'missing',flush=True)
        (root/'exposures.json').write_text(json.dumps(out,indent=2))
        assert result.returncode==0 and (game/'result.txt').read_text()=='PASS' and len(out)==16
        print('16 authentic camera encodes/acknowledged photo uploads:',{str(d):sum(r[1]==d for r in out) for _,d,_ in out})
    finally:
        gate.close()

if __name__=='__main__':
    main()
