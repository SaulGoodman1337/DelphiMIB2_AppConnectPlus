#!/bin/sh
# Einmalig: /extbin/apps/bin/CarPlay -> CarPlay-Starter, OEM-Original als CarPlay.oem
# (umbenannt, nicht kopiert: der Inhalt bleibt bitgleich). CarPlay ist keine AP-Datei.
#   ksh <Karte>/mods/bin/cp/install-cp.sh          installieren / aktualisieren
#   ksh <Karte>/mods/bin/cp/install-cp.sh check    nur pruefen
#   ksh <Karte>/mods/bin/cp/install-cp.sh auto     wie boot.sh (danach CarPlay neu starten, wenn kein iPhone dran)
# Rueckweg: ksh <Karte>/mods/bin/cp/uninstall-cp.sh
# Exitcodes: 0 installiert/aktualisiert, 2 schon aktuell, 1 Fehler (nichts geaendert)
case "$0" in */*) D=${0%/*} ;; *) D=. ;; esac
case "$D" in /*) ;; *) D=$(pwd)/$D ;; esac
MODE=${1:-manual}
BIN=/extbin/apps/bin
LIVE=$BIN/CarPlay
OEM=$LIVE.oem
SIZE=644087
VER=CP_STARTER_VERSION=2
TMP=/ramdisk/sdmods/cp-install
# Owner-Regel: kein rm unter /extbin. Der Starter wird mit cp direkt als $BIN/CarPlay.new
# geschrieben und dann per mv im selben Dateisystem eingesetzt. Kein mv von /ramdisk nach /extbin:
# mv ueber Dateisystemgrenzen startet intern /bin/cp, das es auf dem Radio nicht gibt
# ("mv: error spawning /bin/cp", Geraet 01.12.2026). Reste werden per mv nach $TMP weggeraeumt
# (dabei schlaegt mv ggf. fehl, die Datei bleibt dann als CarPlay.new liegen, harmlos).
stage() { mkdir -p $TMP 2>/dev/null; cp "$D/CarPlay.starter" "$BIN/CarPlay.new" && chmod 755 "$BIN/CarPlay.new"; }
away() { [ -e "$1" ] && mv -f "$1" $TMP/ 2>/dev/null; return 0; }
size() { ls -l "$1" 2>/dev/null | awk '{print $5; exit}'; }
say() { echo "[cp] $*"; }
apple() { lsusb 2>/dev/null | awk '$1=="Vendor"{ if (tolower($3)=="0x05ac") f=1 } END{exit f?0:1}'; }

restart_cp() {
    [ "$MODE" = auto ] || { say "Starter wirkt beim naechsten Start von CarPlay (Radio neu starten)."; return 0; }
    if ! command -v lsusb >/dev/null 2>&1 || apple; then
        say "iPhone/Apple-Geraet am USB oder lsusb fehlt: CarPlay wird nicht neu gestartet, Starter wirkt ab dem naechsten Radiostart."
        return 0
    fi
    slay -f -Q CarPlay >/dev/null 2>&1 && say "CarPlay beendet, procman startet es ueber den Starter neu." || say "CarPlay lief nicht, Starter wirkt beim naechsten Start."
}

say "Pruefe ($(date 2>/dev/null)), Modus $MODE"
[ -f "$D/CarPlay.starter" ] || { say "FEHLT $D/CarPlay.starter"; exit 1; }
if [ -e "$OEM" ]; then
    if grep -q "$VER" "$LIVE" 2>/dev/null; then say "Starter schon installiert (aktuell)"; exit 2; fi
    if grep -q "SD-Overlay CarPlay-Starter" "$LIVE" 2>/dev/null; then
        [ "$MODE" = check ] && { say "aelterer Starter installiert, wuerde aktualisiert"; exit 0; }
        stage && mv -f "$BIN/CarPlay.new" "$LIVE" || { away "$BIN/CarPlay.new"; say "FEHLER beim Aktualisieren"; exit 1; }
        sync 2>/dev/null; say "Starter aktualisiert"; restart_cp; exit 0
    fi
    say "FEHLER: $OEM existiert, $LIVE ist aber kein bekannter Starter: nichts geaendert"; exit 1
fi
[ "$SYSTEM_RUNMODE" != "swdl" ] || { say "FEHLER: SWDL-Modus aktiv"; exit 1; }
if [ ! -f "$LIVE" ] || [ -L "$LIVE" ]; then say "FEHLER: $LIVE ist keine normale Datei"; exit 1; fi
[ "$(size $LIVE)" = $SIZE ] || { say "FEHLER: $LIVE hat $(size $LIVE) Bytes statt $SIZE (andere Firmware?)"; exit 1; }
[ "$MODE" = check ] && { say "Pruefung bestanden (nichts geaendert)"; exit 0; }
# cp nach /extbin prueft zugleich, ob $BIN beschreibbar ist
stage || { away "$BIN/CarPlay.new"; say "FEHLER: $BIN nicht beschreibbar, nichts geaendert"; exit 1; }
mv "$LIVE" "$OEM" || { away "$BIN/CarPlay.new"; say "FEHLER beim Umbenennen, nichts geaendert"; exit 1; }
if ! mv -f "$BIN/CarPlay.new" "$LIVE"; then
    mv -f "$OEM" "$LIVE"; away "$BIN/CarPlay.new"; say "FEHLER beim Einsetzen des Starters, Original zurueck"; exit 1
fi
sync 2>/dev/null
say "OK: $LIVE = Starter, $OEM = OEM-Original ($SIZE Bytes)"
restart_cp
exit 0
