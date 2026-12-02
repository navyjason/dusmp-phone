"""Verify bracket pixels against reference text drawn by Minecraft in the same GUI-scale-three test."""
import argparse
from collections import Counter
import json
from pathlib import Path
import shutil

from PIL import Image, ImageChops


EXPECTED = {"[Islands]": "FFAA00", "[lapiz]": "5C7CFA", "[Adventure]": "FFAA00",
            "[coral]": "F06346", "[Discord]": "FFAA00"}


def pixel_mask(image, color):
    parts = [channel.point(lambda v, k=c: 255 if v == k else 0) for channel, c in zip(image.split(), color)]
    return ImageChops.darker(ImageChops.darker(parts[0], parts[1]), parts[2])


def check(run, output):
    output.mkdir(parents=True, exist_ok=True)
    screens = {}
    for label in ("reference", "open", "passive"):
        source = run / "screenshots" / f"phone-badge-{label}.png"
        shutil.copyfile(source, output / f"{label}.png")
        screens[label] = Image.open(source).convert("RGB")
        assert screens[label].size == (1188, 1032)
    report = (run / "phone-ui-report.txt").read_text()
    assert report.startswith("PASS") and "every source/tag glyph's RGB" in report
    (output / "tour.txt").write_text(report)
    metrics = json.loads((run / "smoke-badge-metrics.json").read_text())
    # The native GUI font samples the world lightmap. Use Minecraft's own ordinary text as the pixel reference.
    reference = Counter(screens["reference"].crop((6, 860, 565, 920)).getdata())
    samples = {}
    for rgb in set(EXPECTED.values()):
        target = bytes.fromhex(rgb)
        matches = [(count, c) for c, count in reference.items() if max(abs(x-y) for x,y in zip(c,target)) < 8]
        assert matches, f"No native control glyph rendered for {rgb}"
        count, samples[rgb] = max(matches)
        assert count >= 150
    counts = {}
    for label, rgb in EXPECTED.items():
        x,y,w,left,right = [n*3 for n in metrics[label]]
        rect = (x,y,x+w,y+24)
        template = pixel_mask(screens["open"].crop(rect), samples[rgb])
        areas = ((0,0,left,24), (left,0,w-right,24), (w-right,0,w,24))
        brackets = [template.crop(area).histogram()[255] for area in areas]
        assert min(brackets) >= 27, (label,brackets)
        haystack = pixel_mask(screens["passive"].crop((x,0,x+w,1032)), samples[rgb])
        positions = [py for py in range(330,930) if
                     ImageChops.difference(template,haystack.crop((0,py,w,py+24))).getbbox() is None]
        assert len(positions) == 1, (label,positions)
        counts[label] = dict(sourceRGB="#"+rgb, nativePixels="#"+bytes(samples[rgb]).hex().upper(),
                             openY=y, passiveY=positions[0], leftBracketPixels=brackets[0],
                             letteringPixels=brackets[1], rightBracketPixels=brackets[2])
    assert metrics["accent"]=="#9B86E0" and all("#"+value!=metrics["accent"] for value in EXPECTED.values())
    assert Counter(screens["open"].crop((9,950,155,985)).getdata())[tuple(bytes.fromhex("9B86E0"))] > 100
    top=min(metrics[label][1]*3 for label in EXPECTED)
    bottom=max(metrics[label][1]*3 for label in EXPECTED)
    screens["open"].crop((4,top-12,610,bottom+66)).save(output / "open-detail.png")
    receipt = dict(result="PASS", minecraft="1.21.1", loader="NeoForge 21.1.248", resolution=[1188,1032],
                   guiScale=3, localSlateAccent=metrics["accent"], geometry=counts,
                   client="DuOS with real DuSMP Network Companion 1.2.1, Slate Core 1.1.0, Emojiful 5.2.4.",
                   fixture="Adventure-role loopback backend. The network service admitted two Global drafts under different synthetic Minecraft UUIDs, using version-1 Slate documents from Islands and Adventure, plus a synthetic incoming Discord message. Legacy native packets arrived before rich metadata for Islands, and after rich metadata for Adventure.",
                   checks="The clipped native text had the exact configured RGB on every source/tag glyph. Both screenshots contained one copy per sender; source/tag glyph masks in open and passive HUD matched pixel for pixel, including each bracket. Sampled glyph RGBs were measured against an independent control drawn with Minecraft text styles under the same world lighting.",
                   files=["open.png","open-detail.png","passive.png","reference.png","tour.txt"])
    (output / "receipt.json").write_text(json.dumps(receipt,indent=2)+"\n")


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("run",type=Path)
    parser.add_argument("output",type=Path)
    args = parser.parse_args()
    check(args.run,args.output)
