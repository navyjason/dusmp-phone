"""Synthetic Slate documents and Global senders for the Adventure-role in-game badge check."""
import hashlib
import json
import uuid

from dusmp_service.phone_teams import NO_TEAM, team_indexes


class BadgeFixture:
    def __init__(self, run, bridge):
        self.run, self.bridge = run, bridge
        teams, self.seeds = [], []
        for source, sender, name, tag, rgb, body in (
            ("islands", "jayy_", "la piece", "lapiz", 0x5C7CFA, "Meet at the docks."),
            ("adventure", "Mira", "Coral Crew", "coral", 0xF06346, "See you on the boat!"),
        ):
            actor, team = str(uuid.uuid4()), str(uuid.uuid4())
            teams.append(dict(id=team, name=name, tag=tag, color=rgb, members=[{"id": actor}]))
            draft = bridge.phone.execute(actor, sender, "", dict(action="send", op=str(uuid.uuid4()), thread="global", text=body))
            self.seeds.append((dict(eventId=draft["id"], source=source, uuid=actor, minecraftName=sender,
                                    displayName="Harbor Ranger" if source == "adventure" else sender, text=body, attachments=[]), draft["relay"]))
        payload = json.dumps(dict(version=1, teams=teams)).encode()
        self.members, _ = team_indexes(payload, hashlib.sha256(payload).hexdigest())
        (run / "smoke-badge-seeds.json").write_text(json.dumps([row for row, relay in self.seeds]))
        for filename in ("smoke-publish-badges", "smoke-badge-routes.json"):
            (run / filename).unlink(missing_ok=True)

    def public_team(self, actor):
        return self.members.get(actor, NO_TEAM)

    def lookup(self, actor, asserted):
        actual = self.public_team(actor)
        return actual if actual.id == asserted else NO_TEAM

    def close(self):
        pass

    def tick(self):
        request = self.run / "smoke-publish-badges"
        if not request.exists():
            return
        request.unlink()
        routes = [self.bridge.admit({**row, "text": relay})["route"] for row, relay in self.seeds]
        assert [(r["senderTeam"], r["teamColor"]) for r in routes] == [("lapiz","#5C7CFA"), ("coral","#F06346")]
        self.bridge.incoming(dict(messageId="271829",authorId="5740",displayName="Moss",discordUsername="mossy",
                                  text="I've got the map."))
        (self.run / "smoke-badge-routes.json").write_text(json.dumps(routes))
