#!/usr/bin/env bash
# Run from android/ after installing osmium, Pillow, Shapely and SciPy.
set -eu
src="${1:?Supply a New Zealand .osm.pbf}"
dest="app/src/main/assets"
mkdir -p "$dest" build/dem
python3 tools/pack.py "$src" build/nz.zip
python3 tools/terrain.py build/dem build/nz.zip
python3 tools/explore.py "$src" build/explore
python3 tools/lookup.py build/explore
python3 tools/overview.py build/nz.zip build/explore
for n in 0 1 2 3 4; do cp "tools/rides/ride$n.json" "build/explore/ride$n"; done
python3 tools/merge.py build/nz.zip build/explore
unzip -tq build/nz.zip
mv build/nz.zip "$dest/nz.zip"
sha256sum "$dest/nz.zip" | cut -d' ' -f1 > "$dest/nz.sha256"
