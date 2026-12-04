"""Package an already-built DuOS release. Requires Python 3.11 or later."""
import argparse
from hashlib import sha256
from io import BytesIO
import json
import re
from pathlib import Path
from tempfile import TemporaryDirectory
import time
import tomllib
from zipfile import ZIP_DEFLATED, ZipFile, ZipInfo


PROJECT = Path(__file__).resolve().parents[1]
DEPS = {
    "camerapture.jar": ("Camerapture-1.10.12+mc1.21.1-neoforge.jar", "camerapture", "1.10.12",
                        "053e003d136876bbde786a701e504495a47e48cf3cd176d2ab29120ce99d92d2"),
    "plasmo.jar": ("plasmovoice-neoforge-1.21.1-2.1.17.jar", "plasmovoice", "2.1.17",
                   "3714890e127dc661031116c845e8d585bd3cd56360cd070b6be9073bd1e2e3de"),
    "voice-proxy.jar": ("PlasmoVoice-Velocity-2.2.0-beta.4.jar", "plasmovoice", "2.2.0-beta.4",
                        "063248889b7b10d0df3d8de16c54b8bbe6ed16a4da9430cd58426c8480182f19"),
    "groups.jar": ("pv-addon-groups-2.0.0-beta.1.jar", "pv-addon-groups", "2.0.0-beta.1",
                   "ff9f81b928fe6d82321429e4651f7d3b1e858855da7e8299115efc0e3a3c865c"),
}


def verify_jar(data, expected_id, version, loader):
    with ZipFile(BytesIO(data)) as jar:
        if jar.testzip() or len(set(jar.namelist())) != len(jar.namelist()):
            raise ValueError(f"Bad or duplicated entries in {expected_id}")
        if loader == "neoforge":
            meta = tomllib.loads(jar.read("META-INF/neoforge.mods.toml").decode())
            mods = [(m["modId"], m["version"]) for m in meta["mods"]]
            if expected_id == "dusmp_phone" and version.encode() not in jar.read("net/dusmp/phone/Voice.class"):
                raise ValueError("Plasmo client addon metadata does not match the handset")
            if expected_id == "dusmp_phone":
                for dependency in meta["dependencies"][expected_id]:
                    if dependency["modId"] != "minecraft" and not re.fullmatch(r"\[[^,\]\s]+,\)", dependency["versionRange"]):
                        raise ValueError(f"{dependency['modId']} needs an inclusive minimum with no upper bound")
                verify_hats(jar)
        else:
            meta = json.loads(jar.read("velocity-plugin.json"))
            mods = [(meta["id"], meta["version"])]
            if expected_id == "dusmp-phone-calls":
                required = {d["id"] for d in meta["dependencies"] if not d.get("optional")}
                if required != {"plasmovoice", "pv-addon-groups"}:
                    raise ValueError("Missing or unexpected Velocity call plugin dependencies")
        if mods != [(expected_id, version)]:
            raise ValueError(f"Expected {expected_id} {version}, found {mods}")


def verify_hats(handset):
    libraries = json.loads(handset.read("META-INF/jarjar/metadata.json"))["jars"]
    hats = []
    for lib in libraries:
        with ZipFile(BytesIO(handset.read(lib["path"]))) as nested:
            if "META-INF/neoforge.mods.toml" not in nested.namelist():
                continue
            mods = tomllib.loads(nested.read("META-INF/neoforge.mods.toml").decode())["mods"]
            for mod in mods:
                if mod["modId"] != "hats":
                    continue
                hats.append(mod["version"])
                names = nested.namelist()
                if nested.testzip() or len(set(names)) != len(names):
                    raise ValueError("Damaged Hats library")
                if any(name.startswith("me/guivnf/mods/hats/client/gui/") and name.endswith("Screen.class") for name in names):
                    raise ValueError("Standalone Hats screen in release")
                models = {n: nested.read(n) for n in names if n.endswith(".tbl")}
                upstream_models = "fd73f4a5c8d81f2e31e59dcfa5069238bbd03df5de97c1eb6c9a1536476203f3"
                if len(models) != 488 or sha256(checksums(models)).hexdigest() != upstream_models:
                    raise ValueError("Hats models or their creator metadata differ from the pinned release")
    if hats != ["21.1.3-mc1.21.1"]:
        raise ValueError(f"Expected one DuSMP Sync compatible Hats library, found {hats}")


def checksums(files):
    return "".join(f"{sha256(data).hexdigest()}  {name}\n" for name, data in sorted(files.items())).encode()


def notices(*names):
    files = {}
    for name in names:
        directory = PROJECT / "third-party" / name
        items = [p for p in directory.rglob("*") if p.is_file()]
        if not items:
            raise FileNotFoundError(f"Missing redistribution materials in {directory}")
        for path in items:
            files[path.relative_to(PROJECT).as_posix()] = path.read_bytes()
    return files


def hats_distribution(project):
    fork = project / "hats-fork"
    source = {}
    for folder, parent in [("src", fork), ("gradle/wrapper", project)]:
        for path in (parent / folder).rglob("*"):
            if path.is_file():
                source[path.relative_to(parent).as_posix()] = path.read_bytes()
    for name in (".gitattributes", "build.gradle", "settings.gradle", "COPYING", "COPYING.LESSER", "NOTICE", "BUILD.md", "UPSTREAM-README.md"):
        source[name] = (fork / name).read_bytes()
    for name in ("gradlew", "gradlew.bat"):
        source[name] = (project / name).read_bytes()
    buffer = BytesIO()
    with ZipFile(buffer, "w") as archive:
        for name, data in sorted(source.items()):
            entry = ZipInfo(name, (1980, 1, 1, 0, 0, 0))
            entry.create_system = 3
            entry.external_attr = (0o100755 if name == "gradlew" else 0o100644) << 16
            archive.writestr(entry, data, compress_type=ZIP_DEFLATED)
    directory = "third-party/hats-renewed/"
    result = {directory + n: source[n] for n in ("COPYING", "COPYING.LESSER", "NOTICE")}
    result[directory + "hats-fork-source.zip"] = buffer.getvalue()
    return result


def package(built_project, release_root):
    version = (PROJECT / "VERSION").read_text().strip()
    if (built_project / "VERSION").read_text().strip() != version:
        raise ValueError("Build source version does not match the release")
    revision = (PROJECT / "release/REVISION").read_text().strip()
    if not revision.isdecimal() or int(revision) < 1:
        raise ValueError("Expected a positive distribution revision")
    distribution = f"{version}-r{revision}"
    destination = release_root / distribution
    if destination.exists():
        raise FileExistsError(f"Release directory already exists: {destination}")
    phone = f"dusmp-phone-1.21.1-{version}.jar"
    calls_version = (PROJECT / "release/CALLS_VERSION").read_text().strip()
    calls = f"dusmp-phone-calls-velocity-{calls_version}.jar"
    entries = [
        ("neoforge", "mods", "dusmp_phone", version, phone, built_project / "build/libs" / phone),
        ("velocity", "plugins", "dusmp-phone-calls", calls_version, calls, built_project / "build/libs" / calls),
        ("velocity", "plugins", "dusmp-network-chat", "1.2.3", "DuSMP-Network-Chat-1.2.3.jar",
         PROJECT.parent / "dusmp-network-chat/proxy/build/DuSMP-Network-Chat-1.2.3.jar"),
    ]
    for local, (filename, mod_id, dep_version, expected) in DEPS.items():
        path = built_project / "build/compile-deps" / local
        if sha256(path.read_bytes()).hexdigest() != expected:
            raise ValueError(f"{filename} does not match the pinned upstream hash")
        loader, folder = ("velocity", "plugins") if local in ("voice-proxy.jar", "groups.jar") else ("neoforge", "mods")
        entries.append((loader, folder, mod_id, dep_version, filename, path))

    player = notices("camerapture", "plasmo-neoforge", "hats-renewed", "mariadb-connector-j") | hats_distribution(built_project)
    player["audio.md"] = (PROJECT / "release/audio.md").read_bytes()
    operator = player | notices("plasmo-velocity", "pv-groups")
    player["INSTALL.md"] = (PROJECT / "release/player.md").read_bytes()
    operator["INSTALL.md"] = (PROJECT / "release/server.md").read_bytes()
    seen = set()
    for loader, folder, mod_id, mod_version, filename, path in entries:
        if (loader, mod_id) in seen:
            raise ValueError(f"More than one {loader} jar is providing {mod_id}")
        seen.add((loader, mod_id))
        data = path.read_bytes()
        verify_jar(data, mod_id, mod_version, loader)
        name = f"{folder}/{filename}"
        if loader == "neoforge":
            player[name] = data
        operator[f"{loader}/{name}"] = data
    player["SHA256SUMS.txt"] = checksums(player)
    operator["SHA256SUMS.txt"] = checksums(operator)
    release_root.mkdir(parents=True, exist_ok=True)
    with TemporaryDirectory(dir=release_root) as temp:
        staged = Path(temp) / distribution
        staged.mkdir()
        archive = staged / f"DuOS-{distribution}-players.zip"
        with ZipFile(archive, "w") as package_zip:
            for name, data in sorted(player.items()):
                entry = ZipInfo(name, (1980, 1, 1, 0, 0, 0))
                entry.create_system = 3
                entry.external_attr = 0o100644 << 16
                package_zip.writestr(entry, data)
        with ZipFile(archive) as package_zip:
            if package_zip.testzip() or sorted(package_zip.namelist()) != sorted(player):
                raise ValueError("Archive verification failed")
            for name, data in player.items():
                if package_zip.read(name) != data:
                    raise ValueError(f"Archive entry differs from its input: {name}")
        for name, data in operator.items():
            path = staged / "server" / name
            path.parent.mkdir(parents=True, exist_ok=True)
            path.write_bytes(data)
            if path.read_bytes() != data:
                raise OSError(f"Operator file verification failed: {path}")
        release_files = {p.relative_to(staged).as_posix(): p.read_bytes() for p in staged.rglob("*") if p.is_file()}
        (staged / "SHA256SUMS.txt").write_bytes(checksums(release_files))
        # Windows scanners can briefly hold a new jar open without sharing directory renames.
        for attempt in range(6):
            try:
                staged.rename(destination)
                break
            except PermissionError:
                if attempt == 5 or destination.exists():
                    raise
                time.sleep(0.25 * 2 ** attempt)
    return destination


if __name__ == "__main__":
    args = argparse.ArgumentParser(description=__doc__)
    args.add_argument("--build-project", type=Path, default=PROJECT)
    args.add_argument("--release-root", type=Path, default=PROJECT.parent / "outputs/dusmp-phone-releases")
    options = args.parse_args()
    print(package(options.build_project.resolve(), options.release_root.resolve()))
