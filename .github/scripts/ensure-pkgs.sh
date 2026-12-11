#!/bin/bash
# Installiert nur fehlende Debian-Pakete (kein apt-get update, wenn alles da ist).
# Auf den eigenen Runnern (Vorlage "klein") sind die Werkzeuge schon installiert -> Aufruf kostet < 1 s;
# auf GitHub-Runnern (Rueckfall) wird wie bisher nachinstalliert.
# Aufruf: ensure-pkgs.sh [--i386] paket...
set -eu
if [ "${1:-}" = "--i386" ]; then
  shift
  dpkg --print-foreign-architectures | grep -qx i386 || sudo dpkg --add-architecture i386
fi
missing=""
for p in "$@"; do dpkg -s "$p" >/dev/null 2>&1 || missing="$missing $p"; done
if [ -n "$missing" ]; then
  echo "ensure-pkgs: installiere$missing"
  sudo apt-get update -qq
  sudo apt-get install -y -qq $missing >/dev/null
else
  echo "ensure-pkgs: alles vorhanden ($*)"
fi
