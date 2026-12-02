"""Populate the disposable local phone through its production service operations before timing."""
from base64 import b64encode
from io import BytesIO
from uuid import NAMESPACE_DNS, uuid5

from PIL import Image, ImageDraw
from dusmp_service.phone_bridge import PhoneBridge


TITLE = "Harbor photo walk"


def landscape(index):
    image = Image.new("RGB", (384, 240), (38 + index * 3, 83 + index, 128 + index))
    ink = ImageDraw.Draw(image)
    sun = 42 + (index * 47) % 310
    ink.ellipse((sun, 15, sun + 29, 44), fill="#ffe59a")
    ridge = [(x, 84 + ((x // 32 + 3 * index) * 31) % 69) for x in range(0, 386, 32)]
    ink.polygon([(0, 180), *ridge, (384, 180)], fill=(37, 84 + index, 72))
    ink.rectangle((0, 162, 384, 240), fill=(37, 123, 139 + index))
    for j in range(12):
        x, y = (index * 17 + j * 67) % 360, 165 + (j * 13 + index) % 73
        ink.line((x, y, x + 17, y), fill="#83d1cf", width=2)
    stream = BytesIO()
    image.save(stream, "PNG")
    return b64encode(stream.getvalue()).decode("ascii")


def seed(gate, who, name):
    actor = lambda action, **kw: gate.act(who, name, action, **kw)
    peer_id = str(uuid5(NAMESPACE_DNS, "duos-local-frame-peer"))
    peer = lambda action, **kw: gate.act(peer_id, "HarborPilot", action, **kw)
    number = peer("home")["number"]
    group = actor("group", title=TITLE)["thread"]
    actor("add", thread=group, number=number)
    photos = [actor("upload", type="photo", title=f"Harbor frame {i:02}", data=landscape(i))["asset"] for i in range(36)]
    stickers = actor("stickers")["assets"]
    sticker = next(row["id"] for row in stickers if row["type"] == "sticker")
    for i, photo in enumerate(photos[:26]):
        post = actor("post", asset=photo, caption=f"Pier {i:02} on the #harbor walk")["id"]
        peer("like", id=post, liked=True)
        if i % 3 == 0:
            peer("story_comment", id=post, text="Meet by the water")
    # This fixture has no Discord connection. Admit signed Global drafts on the same local Phone.
    # admit only needs the Phone handle, preserving the actual relay ID and SQLite transaction.
    bridge = PhoneBridge.__new__(PhoneBridge)
    bridge.phone = gate.phone
    reply = ""
    for i in range(36):
        image = photos[i] if i % 4 == 0 or i == 35 else sticker if i % 4 == 2 else ""
        text = f"Harbor log {i:02} · tide at pier {i % 7 + 1}" + ("\nSee https://example.com/harbor" if i % 5 == 0 else "")
        draft = actor("send", thread="global", text=text, asset=image, reply=reply)
        bridge.admit(dict(source="islands", uuid=who, minecraftName=name, displayName=name,
                          eventId=draft["id"], text=draft["relay"]))
        reply = draft["id"]
        peer("react", thread="global", message=reply, emoji="🔥", active=True)
    reply = ""
    for i in range(52):
        sender = actor if i % 2 else peer
        image = photos[i % len(photos)] if i % 4 == 3 else sticker if i % 4 == 1 else ""
        reply = sender("send", thread=group, text=f"Walk note {i:02} · meet at pier {i % 7 + 1}",
                       asset=image, reply=reply)["id"]
        peer("react", thread=group, message=reply, emoji="👍", active=True)
    assert len(set(photos)) == 36
    for action, args, key, count in (("gallery", {}, "assets", 25), ("feed", {}, "posts", 20),
                                      ("history", {"thread": "global"}, "messages", 25),
                                      ("history", {"thread": group}, "messages", 25)):
        page = actor(action, **args)[key]
        assert len(page) == count and len({row["id"] for row in page}) == count
        if key == "messages":
            assert page[0]["quoted"] and page[0]["reactions"] and page[0]["type"] == "photo"
    return dict(photos=36, posts=26, globalMessages=36, groupMessages=52, group=group)
