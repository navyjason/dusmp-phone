"""Run in a private local copy using the existing retail NeoForge and javac argument files.
No production server connection. The service fixture uses loopback HTTP and temporary SQLite.
Usage: python profile_run.py profile season2.args javac.args working-dir prepare|A1|B1|B2|A2
A = identical pack with embedded Hats extracted and the handset removed; B = shipping handset.
"""
import gzip
import hashlib
import json
import os
from pathlib import Path
import shutil
import subprocess
import sys
import zipfile

profile, retail, compile_args, work = map(Path, sys.argv[1:5])
run = sys.argv[5]
out = Path(__file__).resolve().parent
project = out.parents[1]
java = Path(os.environ["JAVA_HOME"]) / "bin"
game = work / run
candidate = project.parent / "outputs/dusmp-phone-releases/1.8.0-r1/server/neoforge/mods/dusmp-phone-1.21.1-1.8.0.jar"
def sha(file):
    return hashlib.sha256(file.read_bytes()).hexdigest()
original = next((profile/"mods").glob("dusmp-phone-*.jar"))
assert sha(original)==sha(candidate)=="6ce95f270038aff1af0337826d5983007786ff53f715947b77e1bf1960019388"
work.mkdir(parents=True,exist_ok=True)
if run=="prepare":
    classes=work/"classes"
    classes.mkdir(exist_ok=True)
    lines=compile_args.read_text().splitlines()[:7]
    lines[4]='"'+classes.as_posix()+'"'
    lines.append('"'+(out/'ClientPerf.java').as_posix()+'"')
    build=work/"compile.args"
    build.write_text("\n".join(lines))
    subprocess.run([java/"javac","@"+str(build)],check=True)
    with zipfile.ZipFile(work/"probe.jar","w") as jar:
        jar.writestr("META-INF/neoforge.mods.toml",'modLoader="javafml"\nloaderVersion="[4,)"\nlicense="All Rights Reserved"\n[[mods]]\nmodId="dusmp_handshake_probe"\nversion="1"\ndisplayName="Private client performance probe"\n')
        for f in classes.rglob("*.class"):jar.write(f,f.relative_to(classes).as_posix())
    sys.exit(0)
assert run in ("A1","B1","B2","A2") and not game.exists()
mods=game/"mods";mods.mkdir(parents=True)
for mod in (profile/"mods").glob("*.jar"):
    if mod!=original or run.startswith("B"):shutil.copy2(mod,mods/mod.name)
if run.startswith("A"):
    with zipfile.ZipFile(original) as jar:
        nested=json.loads(jar.read("META-INF/jarjar/metadata.json"))["jars"]
        assert len(nested)==1 and nested[0]["identifier"]["artifact"]=="hats-fork"
        n=nested[0]["path"];(mods/Path(n).name).write_bytes(jar.read(n))
shutil.copy2(work/"probe.jar",mods/"benchmark-probe.jar")
options=(profile/"options.txt").read_text(encoding="utf-8").splitlines()
options=[s for s in options if not s.startswith(("fullscreen:","pauseOnLostFocus:","onboardAccessibility:","narrator:","lastServer:"))]
(game/"options.txt").write_text("\n".join(options+["fullscreen:false","pauseOnLostFocus:false","onboardAccessibility:false","narrator:0"])+"\n",encoding="utf-8")
for d in ("resourcepacks","shaderpacks","emojiful"):
    if (profile/d).is_dir():shutil.copytree(profile/d,game/d)
for n in ("emojiful-client.toml","sodium-options.json","sodium-extra-options.json","iris.properties","jade","slate","dusmp_phone-client.toml"):
    src=profile/"config"/n
    dst=game/"config"/n
    dst.parent.mkdir(exist_ok=True,parents=True)
    if src.is_dir():shutil.copytree(src,dst)
    elif src.is_file():shutil.copy2(src,dst)
voice=game/"config/plasmovoice/client.toml"
voice.parent.mkdir(exist_ok=True)
voice.write_text("[voice]\nmicrophone_disabled = true\n")
(game/"config/dynamic_fps.json").write_text('{"enabled":false}')
args=retail.read_text(encoding="utf-8").splitlines()
def arg(key,value):
    args[args.index('"'+key+'"')+1]='"'+value+'"'
arg("--gameDir",game.as_posix());arg("--width","1920");arg("--height","1080");arg("--accessToken","0");arg("--username","DuLocalQA")
args=['"-Xmx6500m"' if x.startswith('"-Xmx') else x for x in args if not x.startswith('"-XX:ActiveProcessorCount')]
launch=game/"launch.args";launch.write_text("\n".join(args))
env={**os.environ,"DUOS_UI_GAME":str(game)}
fixture=subprocess.Popen([sys.executable,str(project/"verification/handset_ui_fixture.py")],env=env,stdout=subprocess.PIPE,stderr=subprocess.STDOUT,text=True,creationflags=subprocess.CREATE_NO_WINDOW)
try:
    if "fixture ready" not in fixture.stdout.readline():raise RuntimeError("service failed to start")
    with (game/"benchmark.log").open("w") as log:
        proc=subprocess.run([java/"java","@"+str(launch)],env=env,cwd=game,stdout=log,stderr=subprocess.STDOUT,timeout=420)
    result=game/"perf.json"
    if not result.exists():raise RuntimeError("no measurements: "+str(game/"benchmark.log"))
    data=json.loads(result.read_text())
    data["releaseSha256"]=sha(candidate);data["profileJarCount"]=len(list((profile/"mods").glob("*.jar")))
    data["javaExit"]=proc.returncode
    selected=json.loads(next(line.split(":",1)[1] for line in options if line.startswith("resourcePacks:")))
    expected_packs={name for name in selected if name.startswith("file/")}
    conditions={
        "releaseEnabledAsExpected":data.get("phone")==run.startswith("B"),
        "native1080p":(data.get("width"),data.get("height"))==(1920,1080),
        "discreteGpu":"NVIDIA" in data.get("renderer",""),
        "renderDistance12":data.get("renderDistance")==12,
        "playerResourcePacks":bool(expected_packs) and expected_packs.issubset(data.get("selectedPacks",[]))
    }
    crashes=list((game/"crash-reports").glob("*-client.txt"))
    data["recoveredClientCrashes"]=[f.name for f in crashes]
    conditions["noStartupCrashRecovery"]=not crashes
    data["checks"]=conditions
    if not all(conditions.values()):data["status"]="failed configuration: "+str(conditions)
    raw={}
    for name in data["cases"]:
        samples=json.loads((game/(name+".ns")).read_text())
        assert len(samples)==data["cases"][name]["frames"]
        raw[name]=samples
    with gzip.open(out/("profile-"+run+"-frames.json.gz"),"wt",encoding="utf-8") as g:
        json.dump(raw,g,separators=(",",":"))
    (out/("profile-"+run+".json")).write_text(json.dumps(data,indent=2))
    print(run,data["status"],data["cases"],flush=True)
    if data["status"]!="pass" or proc.returncode:raise SystemExit(1)
finally:
    fixture.terminate();fixture.wait(timeout=10)

