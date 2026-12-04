"""Loopback-only test service for ./gradlew -PphoneUiSmoke runClient (no Discord publications)."""
import asyncio
from pathlib import Path
import sys
import tempfile
import time

PHONE = Path(__file__).resolve().parents[3]
SERVICE = PHONE.parent / "dusmp-network-service"
sys.path[:0] = [str(SERVICE), str(SERVICE / "tests"), str(SERVICE / ".deps")]

from aiohttp import web
from test_service import FakeDiscord, Clock, TOKENS
from dusmp_service.config import Config
from dusmp_service.core import NetworkService
from dusmp_service.http import create_app, PAYBRO

async def main():
    with tempfile.TemporaryDirectory() as state:
        config = Config(state_dir=Path(state), tokens=TOKENS, bot_token="local-test",
                        guild_id=11, chat_channel_id=12, verification_channel_id=13)
        service = NetworkService(config, FakeDiscord(Clock()))
        phone = service.phone_bridge.phone
        execute = phone.execute
        def delayed_home(actor, name, team, data):
            if data.get("action") == "home" and data.get("pauseForSmokeRespawn") is True:
                time.sleep(4)
            return execute(actor, name, team, data)
        phone.execute = delayed_home
        app = create_app(service, background=False)
        # The integrated test server plays Islands. Adventure has an empty previous world.
        app[PAYBRO].import_world("adventure", [])
        seller = "00000000-0000-0000-0000-000000000999"
        phone.sync_names([dict(uuid=seller, minecraft_name="ShopKeeper", display_name="Lojista", linked=True)])
        runner = web.AppRunner(app, access_log=None)
        await runner.setup()
        try:
            site = web.TCPSite(runner, "127.0.0.1", int(sys.argv[1]) if len(sys.argv)>1 else 0)
            await site.start()
            port = runner.addresses[0][1]
            config_dir = PHONE / "run" / "config"
            config_dir.mkdir(parents=True, exist_ok=True)
            (config_dir / "dusmp-network-service.properties").write_text(
                f"enabled=true\nendpoint=http://127.0.0.1:{port}\ntoken={TOKENS['islands']}\n")
            print("Local phone smoke fixture ready", flush=True)
            await asyncio.Event().wait()
        finally:
            await runner.cleanup()


if __name__ == "__main__":
    asyncio.run(main())
