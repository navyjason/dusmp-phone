"""Loopback HTTP fixture for -PphoneUiSmoke. Both teams and all identities are synthetic."""
import asyncio
import os
from pathlib import Path
import sys
import tempfile
import time
import uuid

project = Path(__file__).resolve().parents[1]
service_dir = project.parent / "dusmp-network-service"
sys.path[:0] = [str(service_dir), str(service_dir / "tests")]
sys.path.append(str(service_dir / ".deps"))
from aiohttp import ClientSession, web
from dusmp_service.config import Config
from dusmp_service.core import NetworkService, ServiceError
from dusmp_service.http import create_app
from test_service import FakeDiscord, Clock, TOKENS

run = Path(os.environ.get("DUOS_UI_GAME",project / "run"))
team_file = run / "smoke-team.txt"


class FixtureTeams:
    def lookup(self, actor, asserted):
        label = team_file.read_text().strip()
        identifier = str(uuid.uuid5(uuid.NAMESPACE_DNS, "dusmp-test-" + label))
        return (identifier, label) if identifier == asserted else ("", "")

    def close(self):
        pass


async def main():
    (run / "config").mkdir(parents=True,exist_ok=True)
    config_path = run / "config/dusmp-network-service.properties"
    previous_config = config_path.read_bytes() if config_path.is_file() else None
    test_config = None
    team_file.write_text("Harbor")
    with tempfile.TemporaryDirectory() as state:
        cfg = Config(state_dir=Path(state), tokens=TOKENS, bot_token="local-test", guild_id=11,
                     chat_channel_id=12, verification_channel_id=13)
        service = NetworkService(cfg, FakeDiscord(Clock()))
        phone = service.phone_bridge.phone
        phone.shared_teams = FixtureTeams()
        badges = None
        if os.getenv("DUOS_BADGE_CHECK"):
            from handset_colors import BadgeFixture
            badges = BadgeFixture(run, service.phone_bridge)
            phone.shared_teams = badges
        if os.getenv("DUOS_MESSAGE_ACTIONS") or os.getenv("DUOS_REACTIONS"):
            from test_service import png
            service.phone_bridge.incoming(
                dict(messageId="271830", authorId="5740", displayName="Moss", discordUsername="mossy", text="Harbor photo"),
                data=png(), title="Harbor.png")
        if os.getenv("DUOS_REACTIONS"):
            await service.phone_bridge.reactions.event("271830", "👍", "5741", True)
        execute = phone.execute
        thumbnail_probe = run / "smoke-thumbnail.txt"
        thumbnail_probe.unlink(missing_ok=True)
        first_photo = ""
        peer = str(uuid.uuid5(uuid.NAMESPACE_DNS, "dusmp-ui-mira"))
        command = run / "smoke-peer-command.txt"
        def as_peer(action, **fields):
            return execute(peer, "Mira", "", {"action": action, "op": str(uuid.uuid4()), **fields})

        if os.getenv("DUOS_INLINE_COMMENTS"):
            from base64 import b64encode
            from test_service import png
            cover=as_peer("upload",type="photo",title="Lighthouse",data=b64encode(png()).decode())["asset"]
            post=as_peer("post",asset=cover,caption="Lighthouse above the #harbor")["id"]
            as_peer("story_comment",id=post,text="See you at the lighthouse")

        tag_fixture_seeded = False
        home_actor = None
        home_scenario = os.getenv("DUOS_HOME_190") or os.getenv("DUOS_PHONE_191")
        awaiting_dm = None
        dm_receipt = run / "smoke-online-dm.txt"
        if os.getenv("DUOS_PHONE_191"):
            dm_receipt.unlink(missing_ok=True)
        home_results = run / "smoke-home-results.txt"
        if home_scenario:
            home_results.write_text("")

        def seed_home_gallery(actor, name):
            from base64 import b64encode
            from io import BytesIO
            from PIL import Image, ImageOps

            with Image.open(project / "verification/camera-landscape/current/photo.webp") as source:
                image = source.convert("RGB")
            pictures = [("The meadow", image), ("Meadow at dusk", ImageOps.colorize(
                ImageOps.grayscale(image), "#211d42", "#ffa376"))]
            for title, picture in pictures:
                with BytesIO() as data:
                    picture.thumbnail((640, 480))
                    picture.save(data, format="PNG")
                    execute(actor, name, "", {"action": "upload", "type": "photo", "title": title,
                            "op": str(uuid.uuid4()), "data": b64encode(data.getvalue()).decode("ascii")})

        fail_first_wallet_read = bool(os.getenv("DUOS_COMMERCE_CHECK"))
        def action(actor, name, unused_backend_team, req):
            nonlocal first_photo, home_actor, awaiting_dm, fail_first_wallet_read, tag_fixture_seeded
            if fail_first_wallet_read and req.get("action") == "bank_identity":
                fail_first_wallet_read = False
                raise ServiceError(503, "Bank directory unavailable")
            if (home_scenario and actor != peer and home_actor is None
                    and req.get("action") in ("open", "home")):
                home_actor = actor
                seed_home_gallery(actor, name)
            if os.getenv("DUOS_ID_BACKDROP") and req.get("action")=="id_design_get" and home_actor is None:
                from dusmp_service.phone_cards import publish
                home_actor=actor
                seed_home_gallery(actor,name)
                publish(phone,actor,{"updatedMs":1,"fields":{"name":name}})
            if req.get("pauseForSmokeRespawn"):
                time.sleep(4)
            team = str(uuid.uuid5(uuid.NAMESPACE_DNS, "dusmp-test-" + team_file.read_text().strip()))
            photo = req.get("asset", "")
            thumbnail = req.get("action") == "open" and req.get("thumb") is True
            if thumbnail and photo and not photo.startswith("pack-") and not first_photo:
                first_photo = photo
                raise ServiceError(429, "Media transfers are busy; retry shortly")
            result = execute(actor, name, team, req)
            if os.getenv("DUOS_QUACK_TAG_CHECK") and not tag_fixture_seeded and actor != peer and req.get("action")=="home":
                from base64 import b64encode
                from test_service import png
                tag_fixture_seeded = True
                photo_id=as_peer("upload",type="photo",title="Lighthouse",data=b64encode(png()).decode())["asset"]
                target="@"+result["number"]
                post_id=as_peer("post",asset=photo_id,caption="Lighthouse for "+target)["id"]
                as_peer("story_comment",id=post_id,text="Meet us here "+target)
            if home_scenario and req.get("homePhoto") and result.get("asset"):
                with home_results.open("a", encoding="ascii") as log:
                    print(result["asset"], file=log)
            if (os.getenv("DUOS_PHONE_191") and req.get("action") == "send"
                    and req.get("text") == "Hello from New Chat"):
                contacts = execute(actor, name, team, {"action": "home"})["contacts"]
                if not any(member["id"] == peer for member in contacts):
                    awaiting_dm = (actor, req["thread"], result["id"])
            if thumbnail and photo == first_photo and "data" in result:
                thumbnail_probe.write_text(photo)
            return result

        phone.execute = action
        app = create_app(service, background=False)
        seller = "00000000-0000-0000-0000-000000000999"
        phone.sync_names([dict(uuid=seller, minecraft_name="ShopKeeper", display_name="Lojista", linked=True)])
        runner = web.AppRunner(app, access_log=None)
        await runner.setup()
        adventure = None
        try:
            await web.TCPSite(runner, "127.0.0.1", 0).start()
            port = runner.addresses[0][1]
            role = "adventure" if badges else "islands"
            test_config = f"enabled=true\nendpoint=http://127.0.0.1:{port}\ntoken={TOKENS[role]}\n".encode()
            config_path.write_bytes(test_config)
            (run / "smoke-peer-number.txt").write_text(as_peer("home")["number"])
            if os.getenv("DUOS_PHONE_191"):
                adventure = ClientSession(base_url=f"http://127.0.0.1:{port}", headers={
                    "Authorization": "Bearer " + TOKENS["adventure"], "X-Player-UUID": peer, "X-Player-Name": "Mira"})

            async def through_adventure(action, **fields):
                async with adventure.post("/v1/phone", json={"action": action, **fields}) as reply:
                    reply.raise_for_status()
                    return await reply.json()

            command.unlink(missing_ok=True)
            print("Local phone UI fixture ready",flush=True)
            while True:
                if badges:
                    badges.tick()
                status = await through_adventure("pulse") if adventure else as_peer("pulse")
                if awaiting_dm:
                    actor, thread, msg_id = awaiting_dm
                    messages = (await through_adventure("history", thread=thread))["messages"]
                    if any(m["id"] == msg_id and m["author"] == actor and m["text"] == "Hello from New Chat"
                           for m in messages):
                        dm_receipt.write_text(thread, encoding="ascii")
                        awaiting_dm = None
                if status.get("state") == "ringing":
                    as_peer("answer", call=status["call"])
                if command.exists():
                    mode, number, *message = command.read_text().split()
                    command.unlink()
                    thread = as_peer("dm", number=number)["thread"]
                    if mode == "dial":
                        as_peer("dial", thread=thread)
                    elif mode == "photo":
                        from base64 import b64encode
                        from test_service import png
                        asset=as_peer("upload",type="photo",title="Map",data=b64encode(png()).decode())["asset"]
                        as_peer("send",thread=thread,text="Map",asset=asset)
                    elif mode == "voice_length":
                        import base64,io,wave
                        out=io.BytesIO()
                        with wave.open(out,"wb") as stream:
                            stream.setparams((1,2,16000,0,"NONE",""));stream.writeframes(bytes(80000))
                        as_peer("send_voice",thread=thread,type="voice",title="Voice note",data=base64.b64encode(out.getvalue()).decode())
                    elif mode == "react_seed":
                        result = as_peer("send", thread=thread, text="Meet by the docks?")
                        as_peer("react", thread=thread, message=result["id"], emoji="❤️", active=True)
                    elif mode == "scroll_rows":
                        for i in range(8):
                            as_peer("send", thread=thread, text=f"Scroll row {i}")
                    elif mode == "paragraph":
                        as_peer("send", thread=thread, text="https://a.org https://b.org\n"+"\n".join(f"Harbor line {n:02}" for n in range(1,27)))
                    elif mode == "say":
                        as_peer("send", thread=thread, text=" ".join(message))
                await asyncio.sleep(.35)
        finally:
            if adventure:
                await adventure.close()
            if test_config is not None and config_path.is_file() and config_path.read_bytes()==test_config:
                if previous_config is None:
                    config_path.unlink()
                else:
                    config_path.write_bytes(previous_config)
            await runner.cleanup()
            phone.close_pool()
            service.store.close()


if __name__ == "__main__":
    asyncio.run(main())
