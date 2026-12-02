"""Verify the binary release in a new scratch directory. The media JVM uses a render callback queue and no window."""
import argparse
import hashlib
import json
import os
from pathlib import Path
import shutil
import subprocess
import tempfile
import zipfile

here = Path(__file__).resolve().parent
project = here.parents[2]
parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument("phase", choices=("prepare", "media", "audio", "udp"))
parser.add_argument("--scratch", type=Path)
args = parser.parse_args()
tmp = args.scratch.resolve() if args.scratch else Path(tempfile.mkdtemp(prefix="duos-180-client-codecs-"))
distribution = project.parent / "outputs/dusmp-phone-releases/1.8.0-r1/server"
print("Scratch", tmp, flush=True)

def release(name):
    return next(distribution.rglob(name))

phone = release("dusmp-phone-1.21.1-1.8.0.jar")
plasmo = release("plasmovoice-neoforge-*.jar")
camera = release("Camerapture-*.jar")
digest = hashlib.sha256(phone.read_bytes()).hexdigest()
if digest != "6ce95f270038aff1af0337826d5983007786ff53f715947b77e1bf1960019388":
    raise SystemExit("Unexpected release handset " + digest)
print("Handset SHA-256", digest, flush=True)
native = [Path(p) for p in (project/"build/moddev/clientLegacyClasspath.txt").read_text().splitlines() if p]
jars = project/"build/moddev/artifacts"
game = [jars/"neoforge-21.1.248-merged.jar", jars/"neoforge-21.1.248.jar"]
nested = tmp/"webp4j.jar"
classes = tmp/"checks"
display = tmp/"display-boundary"

def java(tool, arguments):
    target = tmp/(tool+"-client.args")
    target.write_text("\n".join(json.dumps(str(arg).replace("\\", "/"),ensure_ascii=False) for arg in arguments), encoding="utf-8")
    subprocess.run([shutil.which(tool), "@"+str(target)], cwd=tmp, check=True)

def classpath(items):
    return os.pathsep.join(map(str,items))

common = [classes, phone, plasmo, camera, nested, *game, *native]
if args.phase == "prepare":
    classes.mkdir(exist_ok=True)
    display.mkdir(exist_ok=True)
    with zipfile.ZipFile(camera) as archive:
        nested.write_bytes(archive.read("META-INF/jars/webp4j-1.3.0.jar"))
    voice_src = project/"src/voiceTest/java/net/dusmp/phone"
    java("javac", ["-proc:none", "-encoding", "UTF-8", "-classpath", classpath(common), "-d", classes,
                   *voice_src.glob("*.java"), here/"FullVoiceNoteCheck.java", here/"ClientMediaCheck.java"])
    # Only the decoder process substitutes the exact UI handoff used by PhotoTextures.
    # Do not place these classes on the recording, OpenAL, camera or UDP classpaths.
    (tmp/"Minecraft.java").write_text(
        "package net.minecraft.client; public final class Minecraft { public void execute(Runnable r) "
        "{ net.dusmp.phone.ClientMediaCheck.render.add(r); } }")
    (tmp/"Handset.java").write_text("package net.dusmp.phone; final class Handset { "
                                    "static final net.minecraft.client.Minecraft mc=new net.minecraft.client.Minecraft(); }")
    java("javac", ["-proc:none", "-cp", classpath(common), "-d", display, tmp/"Minecraft.java", tmp/"Handset.java"])
elif args.phase == "udp":
    source = project/"verification/voice-transport"
    fixture = tmp/"fixture"
    shutil.copytree(source, fixture/"verification/voice-transport", dirs_exist_ok=True,
                    ignore=shutil.ignore_patterns("*.json","*.txt","*.md"))
    fixture_build = fixture/"build/moddev"
    fixture_build.mkdir(parents=True, exist_ok=True)
    shutil.copy(project/"build/moddev/clientLegacyClasspath.txt", fixture_build)
    artifacts = fixture_build/"artifacts"
    artifacts.mkdir(exist_ok=True)
    if not (artifacts/game[1].name).exists():
        os.link(game[1], artifacts/game[1].name)
    subprocess.run([shutil.which("python"), fixture/"verification/voice-transport/run.py", "--release", distribution,
                    "--phone", phone, "--load-seconds", "20"], cwd=tmp, check=True)
else:
    checks = ([(common, "FullVoiceNoteCheck"), (common, "VoiceNoteOutputCheck")] if args.phase=="audio" else
              [([display,*common], "ClientMediaCheck", "decoder"), (common, "ClientMediaCheck", "camera")])
    for path, name, *options in checks:
        java("java", ["-Xmx192m","-XX:ActiveProcessorCount=2","-Djava.awt.headless=true","-cp",classpath(path),
                      "net.dusmp.phone."+name,*options])
