"""Verify rolling upgrades with released Minecraft classes and two isolated HTTP service revisions."""
import argparse
import asyncio
import hashlib
import json
import os
from pathlib import Path
import shutil
import subprocess
import sys
import tempfile


project = Path(__file__).resolve().parents[2]
current_service = project.parent / "dusmp-network-service"
old_image = "sha256:db1e3578bc604862a8fd34ca2d96f3e791cdabc770d0d007850391e60900879e"
old_module = "8d5d9ba55a2495863b57c403ab0de2d6f9d2af681a7a5f923075baafcf4782f3"


def digest(path):
    return hashlib.sha256(path.read_bytes()).hexdigest()


async def serve(source, database, child_args):
    sys.path[:0] = [str(source), str(current_service / ".deps")]
    from aiohttp import web
    from dusmp_service.config import Config
    from dusmp_service.core import NetworkService
    from dusmp_service.http import create_app

    cfg = Config(state_dir=database, tokens={"islands": "isolated-upgrade-role"}, bot_token="isolated",
                 guild_id=11, chat_channel_id=12, verification_channel_id=13)
    class NoDiscord:
        ready = False
    service = NetworkService(cfg, NoDiscord())
    paths = {}
    @web.middleware
    async def count(request, handler):
        key = request.path
        paths[key] = paths.get(key, 0) + 1
        return await handler(request)
    app = create_app(service, background=False)
    app.middlewares.insert(0, count)
    runner = web.AppRunner(app, access_log=None)
    await runner.setup()
    try:
        await web.TCPSite(runner, "127.0.0.1", 0).start()
        endpoint = f"http://127.0.0.1:{runner.addresses[0][1]}/v1/phone"
        child_args[child_args.index("ENDPOINT")] = endpoint
        proc = await asyncio.create_subprocess_exec(*child_args)
        if await proc.wait():
            raise RuntimeError("The mixed-version client exited with a failure")
        print("HTTP_ROUTES " + json.dumps(paths), flush=True)
    finally:
        await runner.cleanup()
        service.store.close()


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--old-service", type=Path, required=True, help="directory with dusmp_service from the immutable RC3 image")
    parser.add_argument("--old-jar", type=Path, required=True)
    parser.add_argument("--new-jar", type=Path, required=True)
    parser.add_argument("--out", type=Path, required=True)
    args = parser.parse_args()
    old, new, archive = args.old_jar.resolve(), args.new_jar.resolve(), args.old_service.resolve()
    assert digest(archive / "dusmp_service/phone.py") == old_module
    assert digest(old) == "7f0e62ede6c450729c9e37d663226a2f1811fcf033ac4e18118bf2aa2f78a5b0"
    java = shutil.which("java", path=str(Path(os.environ["JAVA_HOME"]) / "bin"))
    javac = shutil.which("javac", path=str(Path(os.environ["JAVA_HOME"]) / "bin"))
    report = {"oldServiceImage": old_image, "oldServicePhoneSHA256": old_module,
              "candidateServicePhoneSHA256": digest(current_service / "dusmp_service/phone.py"),
              "rc3Jar": old.name, "rc3SHA256": digest(old), "candidateJar": new.name, "candidateSHA256": digest(new),
              "runs": []}
    with tempfile.TemporaryDirectory(prefix="duos-upgrade-check-") as tmp:
        work = Path(tmp)
        moddev = project / "build/moddev"
        deps = (moddev / "clientLegacyClasspath.txt").read_text().splitlines()
        cp = os.pathsep.join([str(work), str(moddev / "artifacts/neoforge-21.1.248.jar"), *deps]).replace("\\", "/")
        argfile = work / "runtime.txt"
        argfile.write_text(f'-classpath\n"{cp}"\n', encoding="utf-8")
        subprocess.run([javac, "@" + str(argfile), "-d", str(work), str(Path(__file__).with_name("UpgradeCheck.java"))], check=True)
        state = work / "service"; state.mkdir()
        for label, client, server, source in (
                ("1.0 handset / RC3 backend and service", new, old, archive),
                ("1.0 handset and backend / RC3 service", new, new, archive),
                ("RC3 handset / 1.0 backend and service", old, new, current_service),
                ("1.0 handset / 1.0 backend and service", new, new, current_service)):
            command = [java, "-Xmx192m", "@" + str(argfile), "UpgradeCheck", str(client), str(server), "ENDPOINT", str(work / "conversation.json"), label]
            child = subprocess.run([sys.executable, __file__, "--server", str(source), str(state), *command],
                                   cwd=work, text=True, capture_output=True)
            if child.returncode:
                raise RuntimeError(child.stdout + child.stderr)
            result = json.loads(next(s[15:] for s in child.stdout.splitlines() if s.startswith("UPGRADE_RESULT ")))
            routes = json.loads(next(s[12:] for s in child.stdout.splitlines() if s.startswith("HTTP_ROUTES ")))
            expected = "pulse" if client == new and source == current_service else "pulse,history"
            assert result["visibleRingHistoryRequests"] == expected, (label, result)
            assert routes.get("/v1/phone/poll", 0) == (0 if server == old else 1 if source == archive else 2), (label, routes)
            result["routes"] = routes
            report["runs"].append(result)
            print(label, "PASS", flush=True)
    report["scope"] = ("Released Wire.send, Frame.CODEC, Wire.Assembly and PhonePoll cross isolated JAR class loaders. "
                       "1.0 backend pulses use its native PhoneReadBatch. Direct backend HTTP is driven by the fixture "
                       "using its normal role and identity headers. Includes no player login, audio or live traffic.")
    args.out.write_text(json.dumps(report, indent=2) + "\n", encoding="utf-8")


if __name__ == "__main__":
    if sys.argv[1:2] == ["--server"]:
        asyncio.run(serve(Path(sys.argv[2]), Path(sys.argv[3]), sys.argv[4:]))
    else:
        main()
