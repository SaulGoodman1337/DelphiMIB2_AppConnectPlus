#!/bin/bash
# Buildroot-Bau fuer die Dongle-Workflows (build-dongle.yml, build-dongle-mainline.yml).
# Aufruf aus dongle/buildroot:  ../../.github/scripts/br-build.sh <board>
#
# Auf Daniels eigenen Runnern (CI_CACHE_DIR gesetzt, JIT-LXC mit /cache) werden dauerhaft
# zwischen den Laeufen gehalten:
#   $CI_CACHE_DIR/buildroot/dl      Quell-Tarballs (BR2_DL_DIR), spart alle Downloads
#   $CI_CACHE_DIR/buildroot/ccache  Compiler-Cache (BR2_CCACHE), Host-Tools, Toolchain, Kernel, Pakete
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
# build-image.sh ruft make -j "$(nproc --all)"; im LXC sind das die 16 Host-Threads
sed -i 's/make -j "\$(nproc --all)"/make -j "${BR_JOBS:-$(nproc --all)}"/' build-image.sh
grep -q 'BR_JOBS' build-image.sh

docker run --rm \
  -v "$(pwd):/app" \
  -v "$C/dl:/dl" \
  -v "$C/ccache:/ccache" \
  -e BR2_DL_DIR=/dl \
  -e BR2_CCACHE_DIR=/ccache \
  -e BR_JOBS="$JOBS" \
  -e CARGO_BUILD_JOBS="$JOBS" \
  aaproxybr /app/build-image.sh "$BOARD" --rmwork
rc=$?
out=buildroot/output/$BOARD
[ -x "$out/host/bin/ccache" ] && CCACHE_DIR="$C/ccache" "$out/host/bin/ccache" -s | sed -n '1,20p' || true
echo "Cache danach: $(du -sh "$C/dl" | cut -f1) dl, $(du -sh "$C/ccache" | cut -f1) ccache"
exit $rc
