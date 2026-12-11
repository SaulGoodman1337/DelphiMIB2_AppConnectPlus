#!/bin/bash
# Buildroot-Container (aaproxybr) bereitstellen. Aufruf aus dongle/buildroot.
# Eigener Runner (CI_CACHE_DIR gesetzt): Image aus /cache/images laden (docker load), sonst bauen und
# dorthin sichern (docker save | zstd), Dateien anderer Staende werden geloescht. Schluessel = Hash aus Dockerfile + UID/GID des Runners.
# GitHub-Runner: wie bisher docker-dev.sh build.
set -euo pipefail
if [ -z "${CI_CACHE_DIR:-}" ] || [ ! -d "$CI_CACHE_DIR" ]; then
  CONTAINER_ENGINE=docker ./docker-dev.sh build
  exit 0
fi
D="$CI_CACHE_DIR/images"
sudo mkdir -p "$D"; sudo chown "$(id -u):$(id -g)" "$D"
key=$( (cat Dockerfile; echo "uid=$(id -u) gid=$(id -g)") | sha256sum | cut -c1-16 )
f="$D/aaproxybr-$key.tar.zst"
t0=$(date +%s)
# alte Staende (anderer Dockerfile-Hash) sofort entfernen: nur der aktuelle Schluessel bleibt
for old in "$D"/aaproxybr-*.tar.zst; do [ -e "$old" ] && [ "$old" != "$f" ] && rm -f "$old"; done
find "$D" -maxdepth 1 -name 'aaproxybr-*.tmp.*' -mmin +60 -delete 2>/dev/null || true   # liegengebliebene Teildateien
if [ -s "$f" ] && zstd -dc "$f" | docker load >/dev/null 2>&1 && docker image inspect aaproxybr >/dev/null 2>&1; then
  echo "Image aaproxybr aus Cache geladen: $f ($(( $(date +%s)-t0 )) s)"
  exit 0
fi
echo "Image-Cache leer/ungueltig ($f): baue neu"
rm -f "$f"
CONTAINER_ENGINE=docker ./docker-dev.sh build
tmp="$f.tmp.$$"
docker save aaproxybr | zstd -q -3 -T0 -o "$tmp" && mv -f "$tmp" "$f" || rm -f "$tmp"
echo "Image gebaut und gesichert: $f ($(du -h "$f" | cut -f1), $(( $(date +%s)-t0 )) s)"
