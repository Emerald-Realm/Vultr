#!/bin/bash
# Builds chapter_track_only.m4b (QuickTime chapter track, no Nero chpl atom, all chapter
# samples in one chunk) and chapters_300.m4b (more chapters than chpl can hold).
set -euo pipefail

cat > /tmp/three_chapters.txt <<'META'
;FFMETADATA1
[CHAPTER]
TIMEBASE=1/1000
START=0
END=10000
title=Opening
[CHAPTER]
TIMEBASE=1/1000
START=10000
END=20000
title=Chapter 1
[CHAPTER]
TIMEBASE=1/1000
START=20000
END=30000
title=Chapter 2
META

ffmpeg -y -f lavfi -i anullsrc=r=44100:cl=mono -f ffmetadata -i /tmp/three_chapters.txt \
  -map 0:a -map_chapters 1 -c:a aac -t 30 -movflags disable_chpl chapter_track_only.m4b

ffmpeg -y -f lavfi -i anullsrc=r=44100:cl=mono -f ffmetadata -i /tmp/three_chapters.txt \
  -map 0:a -map_chapters 1 -c:a libmp3lame -t 30 -id3v2_version 3 id3_chapters.mp3

python3 - <<'PY'
lines = [";FFMETADATA1"]
for i in range(300):
    lines += ["[CHAPTER]", "TIMEBASE=1/1000", f"START={i * 1000}", f"END={(i + 1) * 1000}", f"title=Chapter {i + 1}"]
open("/tmp/chapters_300.txt", "w").write("\n".join(lines) + "\n")
PY
ffmpeg -y -f lavfi -i anullsrc=r=44100:cl=mono -f ffmetadata -i /tmp/chapters_300.txt \
  -map 0:a -map_chapters 1 -c:a aac -t 300 chapters_300.m4b
