#!/usr/bin/env python3
"""Cut one ElevenLabs take into draft-night clips (SPEC 8.5).

A take reads several clips' lines with a long pause between each, in the
order of the batch in batches.json. This finds every pause, takes the
longest as the breaks between lines - one fewer than there are lines - and
stops if a pause inside a line comes close to the shortest break. Each line is
written as
app/src/main/assets/draft_voice/<key>.ogg: mono Vorbis, loudness-matched,
with a few milliseconds of room at either end.

    python3 tools/draft-voice/split.py <batch name> <take.mp3> [--accept]

--accept cuts at the longest pauses even when the margin check fails, for a
take whose breaks have been checked by ear against the lines.
"""
import json
import pathlib
import re
import subprocess
import sys

HERE = pathlib.Path(__file__).resolve().parent
OUT = HERE.parents[1] / "app/src/main/assets/draft_voice"
# Any quiet this long is a candidate break; the longest are the lines' ends.
PAUSE_S = 0.3
# The shortest break must be this much longer than the longest pause kept inside a line.
MARGIN = 1.25
NOISE = "-40dB"
PAD_S = 0.06


def pauses(take: str) -> list[tuple[float, float]]:
    log = subprocess.run(
        ["ffmpeg", "-hide_banner", "-i", take, "-af", f"silencedetect=noise={NOISE}:d={PAUSE_S}", "-f", "null", "-"],
        capture_output=True, text=True, check=True,
    ).stderr
    starts = [float(x) for x in re.findall(r"silence_start: ([\d.]+)", log)]
    ends = [float(x) for x in re.findall(r"silence_end: ([\d.]+)", log)]
    return list(zip(starts, ends))


def duration(take: str) -> float:
    return float(subprocess.run(
        ["ffprobe", "-v", "error", "-show_entries", "format=duration", "-of", "csv=p=0", take],
        capture_output=True, text=True, check=True,
    ).stdout)


def main(batch: str, take: str, accept: bool = False) -> None:
    keys = json.loads((HERE / "batches.json").read_text())[batch]["keys"]
    gaps = pauses(take)
    # A pause before the first word or after the last is not between lines.
    end = duration(take)
    gaps = [(s, e) for s, e in gaps if s > 0.05 and e < end - 0.05]
    if len(gaps) < len(keys) - 1:
        sys.exit(f"{batch}: {len(keys)} lines but only {len(gaps)} pauses - not cutting")
    by_length = sorted(gaps, key=lambda g: g[1] - g[0], reverse=True)
    breaks, inside = by_length[:len(keys) - 1], by_length[len(keys) - 1:]
    shortest = min((e - s for s, e in breaks), default=99.0)
    longest_inside = max((e - s for s, e in inside), default=0.0)
    print(f"{batch}: shortest break {shortest:.2f}s, longest pause inside a line {longest_inside:.2f}s")
    if shortest < MARGIN * longest_inside and not accept:
        sys.exit(f"{batch}: breaks and pauses inside lines are too close to tell apart - not cutting")
    gaps = sorted(breaks)
    bounds = [0.0] + [g for gap in gaps for g in gap] + [end]
    OUT.mkdir(parents=True, exist_ok=True)
    for i, key in enumerate(keys):
        start = max(0.0, bounds[2 * i] - PAD_S)
        stop = min(end, bounds[2 * i + 1] + PAD_S)
        subprocess.run(
            ["ffmpeg", "-hide_banner", "-loglevel", "error", "-y", "-i", take, "-ss", f"{start:.3f}", "-to", f"{stop:.3f}",
             "-af", "loudnorm=I=-16:TP=-1.5:LRA=11,aresample=24000",
             "-ac", "1", "-c:a", "libvorbis", "-q:a", "2", str(OUT / f"{key}.ogg")],
            check=True,
        )
        print(f"{key}: {stop - start:.2f}s")


if __name__ == "__main__":
    main(sys.argv[1], sys.argv[2], "--accept" in sys.argv[3:])
