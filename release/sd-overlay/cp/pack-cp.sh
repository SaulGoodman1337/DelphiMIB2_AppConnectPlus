#!/bin/sh
# Fuegt CP1 (CarPlay) in ein entpacktes SD-Image ein (Host-Werkzeug, nicht fuers Radio).
#   sh pack-cp.sh <image-wurzel> <ordner mit libScreenStream.so.CP1 libAirPlay.so.RX CarPlay.CP60> [on]
# Kopiert mods/cp (Starter, Installer, cp.cfg, Binaries), boot.sh-Block und menu.sh muessen
# schon im Overlay-Stand sein. "on": Schalter ENABLE_CP und INSTALL_CP_STARTER anlegen.
set -eu
here=$(cd "$(dirname "$0")" && pwd)
img=$1; bins=$2
mkdir -p "$img/mods/cp"
cp "$here/CarPlay.starter" "$here/install-cp.sh" "$here/uninstall-cp.sh" "$here/cp.cfg" "$here/LIESMICH-cp.txt" "$img/mods/cp/"
for f in libScreenStream.so.CP1 libAirPlay.so.RX CarPlay.CP60 manifest.json; do cp "$bins/$f" "$img/mods/cp/"; done
( cd "$img/mods/cp" && sha256sum CarPlay.starter install-cp.sh uninstall-cp.sh cp.cfg LIESMICH-cp.txt libScreenStream.so.CP1 libAirPlay.so.RX CarPlay.CP60 > SHA256SUMS.txt )
if [ "${3:-}" = on ]; then : > "$img/mods/ENABLE_CP"; : > "$img/mods/INSTALL_CP_STARTER"; fi
