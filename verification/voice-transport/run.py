"""Use the prepared RC operator files and local NeoForge dependencies; never start Minecraft."""
import argparse
import json
import os
from pathlib import Path
import shutil
import subprocess

here = Path(__file__).resolve().parent
project = here.parents[1]
build = project / "build"
parser=argparse.ArgumentParser(description=__doc__)
parser.add_argument("--release",type=Path,help="Server distribution containing the Plasmo and Groups jars")
parser.add_argument("--phone",type=Path,help="Use this candidate NeoForge handset jar")
parser.add_argument("--load-seconds",type=int,choices=range(1,61),metavar="1–60",help="Run 60 UDP endpoints at 50 frames per second")
args=parser.parse_args()
release = args.release or project.parent / "outputs/dusmp-phone-releases/0.1.0-rc.1-r2/server"
out = build / "voice-transport"
out.mkdir(exist_ok=True)
java_bin = Path(os.environ["JAVA_HOME"]) / "bin" if "JAVA_HOME" in os.environ else Path(shutil.which("javac")).parent
dependencies = [Path(p) for p in (build / "moddev/clientLegacyClasspath.txt").read_text().splitlines() if p]
dependencies += list((build / "moddev/artifacts").glob("neoforge-21.1.248.jar"))
groups = next(release.rglob("pv-addon-groups-*.jar"))
proxy = next(release.rglob("PlasmoVoice-Velocity-*.jar"))
plasmo = next(release.rglob("plasmovoice-neoforge-*.jar"))
phone = args.phone.resolve() if args.phone else next(release.rglob("dusmp-phone-1.21.1-*.jar"))


def command(tool, args, result_name=None):
    # Java's argument-file reader treats unescaped backslashes inside quotes as escapes.
    arg_file = out / (tool + ".args")
    arg_file.write_text("\n".join(json.dumps(str(a).replace("\\", "/"), ensure_ascii=False) for a in args), encoding="utf-8")
    result = subprocess.run([java_bin / tool, "@" + str(arg_file)], check=True, stdout=subprocess.PIPE if result_name else None)
    if result_name:
        (out / result_name).write_bytes(result.stdout)
        print(result.stdout.decode().strip())


def compile_side(side, jars, *sources):
    classes = out / side
    classes.mkdir(exist_ok=True)
    classpath = [classes, *jars, *dependencies]
    command("javac", ["-proc:none", "-encoding", "UTF-8", "-classpath", os.pathsep.join(map(str,classpath)),
                      "-d", classes, here/"LocalVoiceIo.java", *(here/source for source in sources)])
    return classpath


client = compile_side("client", [phone, plasmo], "SyntheticHandset.java", "NoteBoundary.java")
server = compile_side("proxy", [groups, proxy], "LocalGroupsCheck.java", "NoteTestLoader.java", "VoiceLoadCheck.java")
client_paths = out / "client-paths.txt"
client_paths.write_text("\n".join(map(str,client)),encoding="utf-8")
args_for_load=[str(args.load_seconds)] if args.load_seconds else []
command("java", ["-Xmx256m" if args_for_load else "-Xmx96m", "-XX:ActiveProcessorCount=4" if args_for_load else "-XX:ActiveProcessorCount=1", "-classpath", os.pathsep.join(map(str,server)),
                 "net.dusmp.phone.LocalGroupsCheck", client_paths,*args_for_load],result_name="load.json" if args_for_load else "result.txt")
