#!/bin/bash
# Buildroot-Bau fuer die Dongle-Workflows (build-dongle.yml, build-dongle-mainline.yml).
# Aufruf aus dongle/buildroot:  ../../.github/scripts/br-build.sh <board>
#
# Auf Daniels eigenen Runnern (CI_CACHE_DIR gesetzt, JIT-LXC mit /cache) werden dauerhaft
# zwischen den Laeufen gehalten:
#   $CI_CACHE_DIR/buildroot/dl      Quell-Tarballs (BR2_DL_DIR), spart alle Downloads
#   $CI_CACHE_DIR/buildroot/ccache  Compiler-Cache (BR2_CCACHE), Host-Tools, Toolchain, Kernel, Pakete
#   $CI_CACHE_DIR/buildroot/output/<board>-<kanal>  output/ inkrementell (br-keys.py, br-container.sh)
# Zusaetzlich: Parallelitaet auf die zugeteilten Kerne begrenzt (nproc statt nproc --all = Host-Threads),
# sonst laufen in der 6-Kern/6-GiB-LXC 16+ Compiler gleichzeitig und rustc/ld laufen in den OOM.
# Auf GitHub-Runnern (kein CI_CACHE_DIR) bleibt alles wie bisher (docker-dev.sh).
set -euo pipefail
BOARD=${1:?board fehlt}
cfg=external/configs/${BOARD}_defconfig
test -f "$cfg"

if [ -z "${CI_CACHE_DIR:-}" ] || [ ! -d "$CI_CACHE_DIR" ]; then
  echo "Kein CI_CACHE_DIR: Bau wie bisher ohne dauerhaften Cache"
  CONTAINER_ENGINE=docker ./docker-dev.sh "$BOARD" --rmwork
  exit 0
fi

JOBS=$(nproc)
C="$CI_CACHE_DIR/buildroot"
sudo mkdir -p "$C/dl" "$C/ccache"
sudo chown "$(id -u):$(id -g)" "$C" "$C/dl" "$C/ccache"
echo "Cache: $C ($(du -sh "$C/dl" 2>/dev/null | cut -f1) dl, $(du -sh "$C/ccache" 2>/dev/null | cut -f1) ccache), Jobs: $JOBS"
df -h "$CI_CACHE_DIR" | tail -1

# ccache und Jobzahl nur in diesem Bau (Arbeitskopie), nicht im Repo
{
  echo 'BR2_CCACHE=y'
  echo 'BR2_CCACHE_DIR="/ccache"'
  echo 'BR2_CCACHE_INITIAL_SETUP="--max-size=20G"'
  echo 'BR2_CCACHE_USE_BASEDIR=y'
  echo "BR2_JLEVEL=$JOBS"
} >> "$cfg"

# Dauerhaftes output/ je Board und Kanal (inkrementell). Neubau komplett, wenn sich der globale
# Schluessel aendert; sonst nur dirclean der geaenderten Pakete und ihrer Abhaengigen.
# BR_INKREMENT=nein erzwingt einen sauberen Bau.
TAG=${BR_OUT_TAG:-dev}
O="$C/output/$BOARD-$TAG"
sudo mkdir -p "$C/output"; sudo chown "$(id -u):$(id -g)" "$C/output"
exec 9>"$O.lock"
echo "warte auf Sperre $O.lock"; flock 9
mkdir -p "$O"
brc=$(git -C buildroot rev-parse HEAD 2>/dev/null || git ls-tree HEAD buildroot | awk '{print $3}')
python3 "$(dirname "$0")/br-keys.py" "$brc" > "$RUNNER_TEMP/br-keys.json"
DIRCLEAN=$(python3 - "$O/.ci-keys.json" "$RUNNER_TEMP/br-keys.json" "${BR_INKREMENT:-ja}" <<'PY'
import json, sys, os
old_p, new_p, inc = sys.argv[1:4]
new = json.load(open(new_p))
if inc != 'ja' or not os.path.exists(old_p):
    print('VOLL'); sys.exit()
old = json.load(open(old_p))
if old.get('global') != new['global']:
    print('VOLL'); sys.exit()
ch = sorted(p for p in set(old['pkgs']) | set(new['pkgs']) if old['pkgs'].get(p) != new['pkgs'].get(p))
print(' '.join(ch))
PY
)
if [ "$DIRCLEAN" = VOLL ]; then
  echo "Inkrement: kompletter Neubau (kein/anderer globaler Schluessel oder BR_INKREMENT=nein)"
  find "$O" -mindepth 1 -maxdepth 1 ! -name '.ci-keys.json' -exec rm -rf {} +
  DIRCLEAN=""
else
  echo "Inkrement: output wiederverwendet, dirclean: ${DIRCLEAN:-keins}"
fi
rm -f "$O/.ci-keys.json"   # erst nach erfolgreichem Bau neu schreiben
mkdir -p buildroot/output/$BOARD
# Frischer Checkout = neue mtimes; Buildroot-kconfig-Pakete (linux, uboot) vergleichen die Config-
# Datei per mtime mit ihren Stamps und wuerden sonst bei jedem Lauf neu konfigurieren und bauen.
# Geaenderte Dateien erkennt br-keys.py per Inhalt (dirclean bzw. Vollbau), daher alle auf 2000-01-01.
find . -path ./buildroot/output -prune -o -exec touch -h -d '2000-01-01 00:00:00' {} + 2>/dev/null || true

set +e
docker run --rm \
  -v "$(pwd):/app" \
  -v "$O:/app/buildroot/output/$BOARD" \
  -v "$(cd "$(dirname "$0")" && pwd)/br-container.sh:/ci/br-container.sh:ro" \
  -v "$C/dl:/dl" \
  -v "$C/ccache:/ccache" \
  -e BOARD="$BOARD" \
  -e DIRCLEAN="$DIRCLEAN" \
  -e BR2_DL_DIR=/dl \
  -e BR2_CCACHE_DIR=/ccache \
  -e BR_JOBS="$JOBS" \
  -e BR_WATCH="${BR_WATCH:-}" \
  -e CARGO_BUILD_JOBS="$JOBS" \
  aaproxybr /ci/br-container.sh
rc=$?
set -e
[ $rc -eq 0 ] && cp "$RUNNER_TEMP/br-keys.json" "$O/.ci-keys.json"
# Ergebnisse fuer die folgenden Workflow-Schritte an die gewohnte Stelle
rm -rf buildroot/output/$BOARD/images; mkdir -p buildroot/output/$BOARD
cp -a "$O/images" buildroot/output/$BOARD/ 2>/dev/null || true
cp -f "$O/build.log" buildroot/output/$BOARD/ 2>/dev/null || true
for k in $(ls -d "$O"/build/linux-[0-9]* 2>/dev/null); do mkdir -p "buildroot/output/$BOARD/build/$(basename "$k")"; cp -f "$k/.config" "buildroot/output/$BOARD/build/$(basename "$k")/" 2>/dev/null || true; done
[ -x "$O/host/bin/ccache" ] && LD_LIBRARY_PATH="$O/host/lib" CCACHE_DIR="$C/ccache" "$O/host/bin/ccache" -s | sed -n '1,12p' || true
echo "Cache danach: $(du -sh "$C/dl" | cut -f1) dl, $(du -sh "$C/ccache" | cut -f1) ccache, $(du -sh "$O" | cut -f1) output"
exit $rc
