#!/usr/bin/env bash
# Run from android/ after installing osmium and Pillow.
set -eu
src="${1:?Supply a New Zealand .osm.pbf}"
dest="app/src/main/assets"
mkdir -p "$dest" build/dem
python3 tools/pack.py "$src" build/nz.zip
python3 tools/terrain.py build/dem build/nz.zip
unzip -tq build/nz.zip
mv build/nz.zip "$dest/nz.zip"
sha256sum "$dest/nz.zip" | cut -d' ' -f1 > "$dest/nz.sha256"
