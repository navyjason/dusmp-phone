"""Build the client-only voice settings replacement against the exact distributed handset.

Run this with Python 3.11+ and JAVA_HOME pointing to JDK 21. Gradle uses its local
NeoForge compile dependencies. --check-only builds and verifies in a temporary directory.
"""
import argparse
import copy
import hashlib
import json
import os
from pathlib import Path
import re
import shutil
import subprocess
import tempfile
import tomllib
import zipfile


PROJECT = Path(__file__).resolve().parents[1]
PLAYTEST = PROJECT.parent / "outputs/dusmp-phone-playtest"
BASE = PLAYTEST / "mods/dusmp-phone-1.21.1-0.1.0-dev.jar"
BASE_SHA256 = "1fd12df6b2714a8a60103bab2e29e127e0f514f35d1db7c8bcd3163930d4498b"
PLASMO_SHA256 = "3714890e127dc661031116c845e8d585bd3cd56360cd070b6be9073bd1e2e3de"
OUTPUT = PLAYTEST / "voice-settings-client-hotfix"
PACKAGE = "net/dusmp/phone/"
SOURCE_NAMES = ("PhoneVoiceSettings",)
ENTRYPOINTS = {"open":"(Lnet/dusmp/phone/PhoneScreen;)V",
               "opening":"(Lnet/neoforged/neoforge/client/event/ScreenEvent$Opening;)V"}


def sha(data):
    return hashlib.sha256(data).hexdigest()


def args_file(path, values):
    def quote(arg):
        return '"' + str(arg).replace("\\", "/").replace('"', '\\"') + '"'
    path.write_text("\n".join(quote(arg) for arg in values) + "\n", encoding="utf-8")


def jdk_tool(name):
    java = os.environ.get("JAVA_HOME")
    return str(Path(java)/"bin"/name) if java else shutil.which(name)


def verify_entrypoints(jar):
    # These are the two static calls from the pinned Voice.class, including its event method handle.
    output = subprocess.check_output([jdk_tool("javap"),"-classpath",str(jar),"-s","-p",
                                      "net.dusmp.phone.PhoneVoiceSettings"],text=True)
    for name, descriptor in ENTRYPOINTS.items():
        declaration = r"^\s*(?:(?:public|protected) )?static void " + name + r"\([^\n]*\);\s+descriptor: "
        if not re.search(declaration+re.escape(descriptor)+r"\s*$",output,re.MULTILINE):
            raise RuntimeError(f"Missing pinned voice call {name}{descriptor}")


def compile_client(temp):
    # Read the real mod project's dependency graph but leave its build outputs and other classes out of javac's lookup.
    init = temp / "classpath.gradle"
    init.write_text("""allprojects {
    plugins.withId('java') {
        tasks.register('voiceHotfixClasspath') {
            dependsOn 'createMinecraftArtifacts', 'resolveVoice', 'resolveCamera'
            doLast {
                new File(System.getProperty('dusmp.voiceHotfixClasspath')).text = sourceSets.main.compileClasspath.asPath
            }
        }
    }
}
""", encoding="utf-8")
    dependencies = temp / "classpath.txt"
    wrapper = PROJECT / ("gradlew.bat" if os.name == "nt" else "gradlew")
    subprocess.run([str(wrapper),"--offline","--quiet","--init-script",str(init),
                    f"-Ddusmp.voiceHotfixClasspath={dependencies}","voiceHotfixClasspath"],cwd=PROJECT,check=True)
    classpath = [Path(p) for p in dependencies.read_text(encoding="utf-8").split(os.pathsep)]
    if not any(p.is_file() and p.name=="plasmo.jar" and sha(p.read_bytes())==PLASMO_SHA256 for p in classpath):
        raise RuntimeError("The pinned Plasmo Voice dependency is missing")
    if any(p.is_dir() for p in classpath):
        raise RuntimeError("Unexpected classes directory in compile dependencies")
    javac = jdk_tool("javac")
    version = subprocess.check_output([javac,"--version"],text=True).strip()
    if not version.startswith("javac 21"):
        raise RuntimeError("Set JAVA_HOME to JDK 21")
    compiled = temp / "compiled"
    compiled.mkdir()
    empty = temp / "empty-sourcepath"
    empty.mkdir()
    src = PROJECT / "src/main/java" / PACKAGE
    sources = [src/(name+".java") for name in SOURCE_NAMES]
    javac_args = temp / "javac.args"
    args_file(javac_args,["--release","21","-proc:none","-g","-encoding","UTF-8","-d",compiled,
                          "-sourcepath",empty,"-classpath",os.pathsep.join(map(str,[BASE,*classpath])),*sources])
    subprocess.run([javac,"@"+str(javac_args)],check=True)
    result = {p.relative_to(compiled).as_posix():p.read_bytes() for p in compiled.rglob("*.class")}
    if not result or any(not name.startswith(PACKAGE) or name[len(PACKAGE):].split("$")[0].removesuffix(".class") not in SOURCE_NAMES
                         for name in result):
        raise RuntimeError("The isolated compilation produced unexpected classes")
    return result, {p.name:sha(p.read_bytes()) for p in sources}, version


def compare(original, replacement, allowed):
    with zipfile.ZipFile(original) as before, zipfile.ZipFile(replacement) as after:
        old, new = set(before.namelist()), set(after.namelist())
        if len(old)!=len(before.namelist()) or len(new)!=len(after.namelist()):
            raise RuntimeError("Duplicate archive entry")
        if old-new or new-old-allowed or after.testzip() is not None:
            raise RuntimeError("Archive entry set or CRC verification failed")
        same, changed = {}, {}
        for name in sorted(new):
            current = sha(after.read(name))
            former = sha(before.read(name)) if name in old else None
            if former==current:
                same[name]=current
            else:
                if name not in allowed:
                    raise RuntimeError("Unrelated entry changed: "+name)
                changed[name]={"original":former,"replacement":current}
        if not changed:
            raise RuntimeError("The hotfix did not change any class")
        metadata=tomllib.loads(after.read("META-INF/neoforge.mods.toml").decode())
        return {"mod":metadata["mods"][0]["modId"],"modVersion":metadata["mods"][0]["version"],
                "changedEntries":changed,"unchangedEntryCount":len(same),"unchangedEntries":same}


def package(check_only, output=OUTPUT):
    if sha(BASE.read_bytes()) != BASE_SHA256:
        raise RuntimeError("Original handset differs from the distributed 1fd12df6 build")
    if output != OUTPUT and not output.resolve().is_relative_to(Path(tempfile.gettempdir()).resolve()):
        raise RuntimeError("Private candidates must use a separate temporary directory")
    with tempfile.TemporaryDirectory() as work:
        temp = Path(work)
        overlays, sources, version = compile_client(temp)
        target = temp / BASE.name
        with zipfile.ZipFile(BASE) as original, zipfile.ZipFile(target,"w") as replacement:
            replacement.comment=original.comment
            names=set(original.namelist())
            for entry in original.infolist():
                replacement.writestr(copy.copy(entry),overlays.get(entry.filename,original.read(entry)))
            for name in sorted(set(overlays)-names):
                entry=zipfile.ZipInfo(name,date_time=(1980,1,1,0,0,0))
                entry.compress_type=zipfile.ZIP_DEFLATED
                replacement.writestr(entry,overlays[name])
        receipt=compare(BASE,target,set(overlays))
        verify_entrypoints(BASE)
        verify_entrypoints(target)
        receipt.update({"baseJar":BASE.name,"baseSha256":BASE_SHA256,"replacementSha256":sha(target.read_bytes()),
                        "plasmoSha256":PLASMO_SHA256,"compiler":version,"sourceSha256":sources,
                        "verifiedPinnedVoiceEntrypoints":ENTRYPOINTS})
        if not check_only:
            output.mkdir(parents=True,exist_ok=True)
            files={output/BASE.name:target.read_bytes(),output/"receipt.json":(json.dumps(receipt,indent=2)+"\n").encode()}
            for dest,content in files.items():
                if dest.exists() and dest.read_bytes()!=content:
                    raise RuntimeError("A different hotfix already exists at "+str(dest))
            for dest,content in files.items():
                if not dest.exists():
                    with tempfile.NamedTemporaryFile(dir=output,delete=False) as pending:
                        try:
                            pending.write(content)
                            pending.close()
                            Path(pending.name).replace(dest)
                        finally:
                            Path(pending.name).unlink(missing_ok=True)
        print(json.dumps({key:receipt[key] for key in ("baseSha256","replacementSha256","changedEntries","unchangedEntryCount")},indent=2))


if __name__=="__main__":
    parser=argparse.ArgumentParser(description=__doc__,formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--check-only",action="store_true")
    parser.add_argument("--private-output",type=Path,help="write an isolated candidate under the system temporary directory")
    options=parser.parse_args()
    package(options.check_only,options.private_output or OUTPUT)
