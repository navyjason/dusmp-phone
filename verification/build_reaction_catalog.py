"""Build the bundled Unicode 17 reaction catalog and Twemoji 17.0.3 sheets from pinned upstream inputs."""
from io import BytesIO
from pathlib import Path
from zipfile import ZipFile
import argparse
import re
from PIL import Image

PROJECT = Path(__file__).resolve().parents[1]
ASSETS = PROJECT / "src/main/resources/assets/dusmp_phone"
SERVICE = PROJECT.parent / "dusmp-network-service/dusmp_service/data"
ATTRIBUTION = PROJECT / "src/main/resources/META-INF/emoji"
RECORD = re.compile(r"^([0-9A-F ]+);\s*([a-z-]+)\s*#\s*\S+ E[\d.]+ (.+)$")

def build(test_file, artwork, unicode_license):
    canonical = {}
    alternatives = {}
    for line in test_file.read_text(encoding="utf-8").splitlines():
        match = RECORD.match(line)
        if not match:
            continue
        points, status, name = match.groups()
        glyph = "".join(chr(int(point, 16)) for point in points.split())
        key = glyph.replace("\ufe0f", "")
        if status in {"fully-qualified", "component"}:
            assert key not in canonical
            canonical[key] = (glyph, name)
        else:
            alternatives.setdefault(key, []).append(glyph)
    assert len(canonical) == 3953 and alternatives.keys() <= canonical.keys()
    labels, whitelist = [], []
    icons = ASSETS / "textures/gui/emoji"
    icons.mkdir(parents=True, exist_ok=True)
    (ASSETS/"emoji").mkdir(exist_ok=True)
    SERVICE.mkdir(exist_ok=True)
    ATTRIBUTION.mkdir(parents=True, exist_ok=True)
    with ZipFile(artwork) as archive:
        images = {Path(p).stem: p for p in archive.namelist() if "/assets/72x72/" in p and p.endswith(".png")}
        for i, (key, (glyph, name)) in enumerate(canonical.items()):
            labels.append(glyph + "\t" + name)
            whitelist.append(labels[-1] + "\t" + " ".join(alternatives.get(key, ())))
            full = "-".join(format(ord(c), "x") for c in glyph)
            image = images.get(full) or images[full.replace("-fe0f", "")]
            if i % 256 == 0:
                sheet = Image.new("RGBA", (256, 256))
            with Image.open(BytesIO(archive.read(image))) as src:
                icon = src.convert("RGBA").resize((16,16), Image.Resampling.LANCZOS)
                assert icon.getbbox(), name
            sheet.paste(icon, (i % 16 * 16, (i % 256) // 16 * 16))
            if i % 256 == 255 or i+1 == len(canonical):
                sheet.save(icons / f"standard_{i//256}.png", optimize=True)
        (ATTRIBUTION/"LICENSE-Twemoji.txt").write_bytes(archive.read("twemoji-17.0.3/LICENSE-GRAPHICS"))
    (ATTRIBUTION/"LICENSE-Unicode.txt").write_bytes(unicode_license.read_bytes())
    (SERVICE/"LICENSE-Unicode.txt").write_bytes(unicode_license.read_bytes())
    for path, rows in [(ASSETS/"emoji/standard.tsv", labels),(SERVICE/"standard_emoji.tsv", whitelist)]:
        path.write_text("\n".join(rows)+"\n", encoding="utf-8", newline="\n")
    print(f"{len(labels)} standard entries, {sum(map(len,alternatives.values()))} qualification aliases")

if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    for name in ("test_file","artwork","unicode_license"):
        parser.add_argument(name, type=Path)
    args = parser.parse_args()
    build(args.test_file, args.artwork, args.unicode_license)
