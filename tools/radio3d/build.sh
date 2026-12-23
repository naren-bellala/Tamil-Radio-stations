#!/bin/bash
# Renders every picture (about 10 minutes on 4 cores) and packs them for the Android app.
#   PY=/path/to/python-with-bpy tools/radio3d/build.sh [work-dir]
set -e
cd "$(dirname "$0")"
PY=${PY:-python3}; WORK=${1:-/tmp/radio3d}; mkdir -p "$WORK"
for l in phone wide; do
  case $l in *wide) s=${WIDE_SCALE:-2};; *) s=${PHONE_SCALE:-3};; esac
  for p in off on wheel0 wheel1 wheel2 wheel3 wheel4 wheel5; do
    [ -f "$WORK/$l-$p.png" ] || "$PY" render.py $l $p $s ${SPP:-28} "$WORK/$l-$p.png" >/dev/null 2>&1
  done
done
[ -f "$WORK/phone-room.png" ] || "$PY" render.py phone room 1.2 24 "$WORK/phone-room.png" >/dev/null 2>&1
[ -f "$WORK/wide-room.png" ] || "$PY" render.py wide room .8 24 "$WORK/wide-room.png" >/dev/null 2>&1
python3 pack.py "$WORK"
