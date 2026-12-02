"""Summarize measured frame intervals and cross-check each rich-UI window against its retail widget/media proof."""
import argparse
import csv
import hashlib
import json
from pathlib import Path


def quantile(values, q):
    ordered = sorted(values)
    index = (len(ordered) - 1) * q
    a = int(index)
    return ordered[a] + (ordered[min(a + 1, len(ordered) - 1)] - ordered[a]) * (index - a)


def window(frames):
    wall = [int(f["wall_ns"])/1e6 for f in frames]
    gpu = [int(f["gpu_ns"])/1e6 for f in frames if int(f["gpu_ns"]) > 0]
    output = {"frames": len(wall), "sampledSeconds": round(sum(wall)/1000, 3),
              "meanFPS": round(1000*len(wall)/sum(wall), 1),
              "wallMs": {f"p{q}": round(quantile(wall, q/100), 3) for q in (50, 95, 99)},
              "GPUms": {f"p{q}": round(quantile(gpu, q/100), 3) for q in (50, 95, 99)} if gpu else {},
              "GPUframes": len(gpu),
              "over16_67ms": sum(t > 1000/60 for t in wall), "over33_33ms": sum(t > 1000/30 for t in wall)}
    return output


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("run", type=Path, help="retail run root with independent 1280/game and 1920/game directories")
    parser.add_argument("out", type=Path)
    args = parser.parse_args()
    suite = Path(__file__).resolve().parents[4]
    release = suite/"outputs/dusmp-phone-releases/1.8.0-r1/server/neoforge/mods/dusmp-phone-1.21.1-1.8.0.jar"
    digest = hashlib.sha256(release.read_bytes()).hexdigest()
    assert digest == "6ce95f270038aff1af0337826d5983007786ff53f715947b77e1bf1960019388"
    report = {"releaseSHA256": digest,
              "initialSeed": {"photos":36,"posts":26,"globalMessages":36,"privateGroupMessages":52},
              "gallery": "The picker contains seeded Harbor images and authentic photos saved during the camera windows. Readiness requires an authenticated populated page and real GPU textures for visible media.",
              "timing": "One 140-game-tick mixed scroll interval per app per framebuffer. Mean FPS is reciprocal mean frametime. GPU timings are asynchronous OpenGL timestamps. The before/after gameplay intervals include world rendering. Detail retrieval in this fixture used a loopback service.",
              "coverage": "Frame-time summaries require real service pages, successful native scroll inputs, unique visible row IDs, hydrated textures registered as DynamicTexture, and reply/reaction content on Global and DuSocial. Media samples count individual visible rows every five game ticks.",
              "windows": {}}
    for size in ("1280x720","1920x1080"):
        w,h = size.split("x")
        game = args.run/w/"game"
        assert (game/"result.txt").read_text().strip() == "PASS"
        profile = next((game/"mods").glob("*phone*1.8.0.jar"))
        assert hashlib.sha256(profile.read_bytes()).hexdigest() == digest
        log = (game/"evidence.txt").read_text(encoding="utf-8").splitlines()
        csvpath = game/"frames.csv"
        with csvpath.open(encoding="utf-8", newline="") as stream:
            groups = {}
            for row in csv.DictReader(stream):
                groups.setdefault(row["scenario"], []).append(row)
        baseline = {side: window(groups[f"{size}/gameplay_{side}"]) for side in ("start","end")}
        data = {"gameplay": baseline, "apps": {}, "rawFramesSHA256": hashlib.sha256(csvpath.read_bytes()).hexdigest(),
                "environment": [s for s in log if "OpenGL=" in s or "world seed=" in s]}
        for mode in ("global_rich","gallery_scroll","quack_scroll","social_scroll"):
            needle = f"coverage Window[w={w}, h={h}, mode={mode}] "
            lines = [s for s in log if s.startswith(needle)]
            assert len(lines) == 1, (size,mode)
            proof = json.loads(lines[0][len(needle):])
            assert proof["differentVisibleRows"] > proof["startingVisibleRows"] and proof["differentVisibleGpuTextures"] >= 2
            assert proof["decodedVisibleMediaRowSamples"] > 0 and proof["wheelEvents"] >= 3
            if mode in ("global_rich", "social_scroll"):
                assert proof["reactionRowSamples"] > 0 and proof["quotedRowSamples"] > 0
            stats = window(groups[f"{size}/{mode}"])
            assert stats["frames"] > 30 and stats["sampledSeconds"] >= 5
            data["apps"][mode] = {**stats, "content": proof}
        report["windows"][size] = data
    args.out.parent.mkdir(parents=True,exist_ok=True)
    args.out.write_text(json.dumps(report,indent=2)+"\n",encoding="utf-8")
    print(args.out)


if __name__ == "__main__":
    main()
