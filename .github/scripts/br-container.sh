#!/bin/bash
# Laeuft IM Buildroot-Container (/app = dongle/buildroot). Wie build-image.sh, aber mit
# gezieltem dirclean geaenderter Pakete (inkl. aller abhaengigen) vor dem Bau.
# Env: BOARD, BR_JOBS, DIRCLEAN (Paketliste, leer = keins)
set -euo pipefail
cd /app
EXT=/app/external; BRD=/app/buildroot; OUT=$BRD/output/$BOARD
sudo chmod a+w $EXT/configs
$EXT/scripts/defconfig_merger.sh "$BOARD"
if [ ! -f $BRD/.stamp_patched ]; then
  for p in $(ls /app/br-patches/*.patch | sort); do sudo patch -s -p1 -d $BRD < "$p"; done
  sudo touch $BRD/.stamp_patched
fi
mkdir -p "$OUT"
make BR2_EXTERNAL=$EXT -C $BRD O=$OUT defconfig BR2_DEFCONFIG=$EXT/configs/gen_${BOARD}_defconfig >/dev/null
[ -f "$OUT/local.mk" ] && sed -i '/RM_WORK/d' "$OUT/local.mk"
cd "$OUT"
if [ -n "${DIRCLEAN:-}" ]; then
  targets=" $(make -s show-targets 2>/dev/null) "
  todo=""
  for p in $DIRCLEAN; do
    case "$targets" in *" $p "*) ;; *) echo "dirclean: $p nicht im Bau, uebersprungen"; continue ;; esac
    todo="$todo $p $(make -s $p-show-recursive-rdepends 2>/dev/null)"
  done
  for p in $(echo $todo | tr ' ' '\n' | sort -u); do
    case "$targets" in *" $p "*) echo "dirclean $p"; make -s $p-dirclean ;; esac
  done
fi
rm -f images/update_image.swu
# Diagnose (BR_WATCH=1): Zahl der leeren Verzeichnisse in target/ beobachten und mit dem laufenden Bauschritt loggen
if [ "${BR_WATCH:-}" = 1 ]; then
  echo "WATCH-Start: $(pwd)"
  ( last=-1; while sleep 2; do
      n=$(find target -type d -empty 2>/dev/null | wc -l)
      if [ "$n" != "$last" ]; then
        echo "WATCH $(date +%T) leere_Verz=$n proc=$([ -d target/proc ] && echo ja || echo nein) tmp=$([ -d target/tmp ] && echo ja || echo nein) schritt=$(grep '>>>' build.log 2>/dev/null | tail -1 | cut -c1-80)"
        last=$n
      fi
    done ) &
fi
set -o pipefail
# Ein zweiter Versuch mit -j1 faengt Install-Races einzelner Pakete ab (gesehen 10.12.: dbus
# install-data-hook "mkdir target/var/run: File exists"); make setzt beim fehlgeschlagenen Paket fort.
make -j "$BR_JOBS" 2>&1 | tee build.log | { grep --line-buffered '>>>' || true; } || {
  echo "=== Erster Versuch fehlgeschlagen, letzte 40 Zeilen; zweiter Versuch mit -j1 ==="; tail -40 build.log
  make -j1 2>&1 | tee build2.log | { grep --line-buffered '>>>' || true; } || {
    echo "=== Buildroot-Bau fehlgeschlagen, letzte 200 Zeilen ==="; tail -200 build2.log; exit 1; }
  cat build2.log >> build.log; }
