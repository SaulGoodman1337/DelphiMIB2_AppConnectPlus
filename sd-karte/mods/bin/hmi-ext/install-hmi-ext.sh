#!/bin/sh
# Installiert die gemeinsame HMI-Erweiterung (Bundle 77 "AAHmiExt": AA-Titel im Kombi,
# spaeter AA-Navi) in das VW-HMI. Geaendert werden NUR zwei Dateien, beide nicht AP-geschuetzt:
#   /extbin/apps/hmi/HMI/jar/TestInterface-H29.319.115.jar   (OEM-Inhalt + eigene Klassen)
#   /extbin/apps/hmi/HMI/config/bundles.properties           (+ Bundle 77 in Lateload)
# runHMI.sh, vwjxe.ifs und alle 11 AP-Pruefdateien bleiben unberuehrt.
# Die OEM-Originale werden nach .../jar/oem/ und .../config/oem/ gesichert (und auf die Karte).
# Wirkt ab dem naechsten Radiostart.
#   ksh <karte>/mods/bin/hmi-ext/install-hmi-ext.sh          pruefen und installieren
#   ksh <karte>/mods/bin/hmi-ext/install-hmi-ext.sh check    nur pruefen
# Rueckweg: ksh <karte>/mods/bin/hmi-ext/uninstall-hmi-ext.sh
# Exitcodes: 0 installiert/aktualisiert, 2 schon aktuell, 1 Fehler (nichts geaendert)
case "$0" in */*) D=${0%/*} ;; *) D=. ;; esac
case "$D" in /*) ;; *) D=$(pwd)/$D ;; esac
MODE=${1:-manual}
HMI=${HMI_TEST_ROOT:-}/extbin/apps/hmi/HMI   # HMI_TEST_ROOT only for host tests
JAR=$HMI/jar/TestInterface-H29.319.115.jar
PROPS=$HMI/config/bundles.properties
OJAR=$HMI/jar/oem/TestInterface-H29.319.115.jar
OPROPS=$HMI/config/oem/bundles.properties
. "$D/sizes.txt"
size() { ls -l "$1" 2>/dev/null | awk '{print $5; exit}'; }
# cmp gibt es evtl. nicht auf dem Radio: dann nur Groessenvergleich
same() { if command -v cmp >/dev/null 2>&1; then cmp -s "$1" "$2"; else [ -n "$(size $1)" ] && [ "$(size $1)" = "$(size $2)" ]; fi; }
FAIL=""
ok()  { echo "[hmi-ext] OK    $*"; }
bad() { FAIL=1; echo "[hmi-ext] FEHLT $*"; }

echo "[hmi-ext] Pruefe Voraussetzungen ($(date 2>/dev/null)), Modus $MODE"
[ "$SYSTEM_RUNMODE" != "swdl" ] && ok "kein SWDL-Modus" || bad "SWDL-Modus aktiv"
[ "$(size $D/TestInterface-H29.319.115.jar)" = "$NEW_JAR" ] && ok "neues Jar auf der Karte" || bad "mods/bin/hmi-ext/TestInterface-H29.319.115.jar ($NEW_JAR Bytes)"
[ "$(size $D/bundles.properties)" = "$NEW_PROPS" ] && ok "neue bundles.properties auf der Karte" || bad "mods/bin/hmi-ext/bundles.properties ($NEW_PROPS Bytes)"
grep -q "Bundle.Activator.77 = aahmi.Activator" "$D/bundles.properties" 2>/dev/null || bad "Karten-bundles.properties ohne Bundle 77"

if [ "$(size $JAR)" = "$NEW_JAR" ] && [ "$(size $PROPS)" = "$NEW_PROPS" ] && same "$D/TestInterface-H29.319.115.jar" "$JAR" && same "$D/bundles.properties" "$PROPS"; then
    echo "[hmi-ext] Bereits diese Version installiert, nichts zu tun"; exit 2
fi
# Installiert ist entweder OEM (dann sichern) oder eine aeltere AAHmiExt (Sicherung existiert)
if [ -f "$OJAR" ] && [ -f "$OPROPS" ]; then
    [ "$(size $OJAR)" = "$OEM_JAR" ] && [ "$(size $OPROPS)" = "$OEM_PROPS" ] && ok "OEM-Sicherung vorhanden (Update)" || bad "OEM-Sicherung in oem/ hat falsche Groesse"
    if ! grep -q "Bundle.Activator.77 = aahmi.Activator" "$PROPS" 2>/dev/null; then
        { [ "$(size $PROPS)" = "$OEM_PROPS" ] && same "$PROPS" "$OPROPS"; } && ok "$PROPS ist wieder OEM" || bad "$PROPS ist weder OEM noch AAHmiExt"
    fi
    BACKUP=0
else
    [ "$(size $JAR)" = "$OEM_JAR" ] && ok "$JAR ist OEM ($OEM_JAR Bytes)" || bad "$JAR hat $(size $JAR) statt $OEM_JAR Bytes (andere Firmware?)"
    [ "$(size $PROPS)" = "$OEM_PROPS" ] && ok "$PROPS ist OEM ($OEM_PROPS Bytes)" || bad "$PROPS hat $(size $PROPS) statt $OEM_PROPS Bytes"
    grep -q "^Bundle.Startup.Lateload = 61,62,75,70,71$" "$PROPS" 2>/dev/null && ok "Lateload-Zeile wie erwartet" || bad "Lateload-Zeile unbekannt"
    grep -q "Bundle.Name.77" "$PROPS" 2>/dev/null && bad "Bundle-ID 77 schon belegt"
    BACKUP=1
fi
if touch $HMI/jar/.hmi-ext-test 2>/dev/null && touch $HMI/config/.hmi-ext-test 2>/dev/null; then
    rm -f $HMI/jar/.hmi-ext-test $HMI/config/.hmi-ext-test; ok "$HMI beschreibbar"
else bad "$HMI nicht beschreibbar"; fi
if [ -n "$FAIL" ]; then echo "[hmi-ext] ABBRUCH: Voraussetzungen nicht erfuellt, nichts geaendert"; exit 1; fi
[ "$MODE" = check ] && { echo "[hmi-ext] Pruefung bestanden (nur check, nichts geaendert)"; exit 0; }

if [ $BACKUP = 1 ]; then
    mkdir -p $HMI/jar/oem $HMI/config/oem "$D/backup" 2>/dev/null
    cp "$JAR" "$D/backup/" 2>/dev/null; cp "$PROPS" "$D/backup/" 2>/dev/null
    if ! { cp "$JAR" "$OJAR.part" && [ "$(size $OJAR.part)" = "$OEM_JAR" ] && mv -f "$OJAR.part" "$OJAR" \
        && cp "$PROPS" "$OPROPS.part" && [ "$(size $OPROPS.part)" = "$OEM_PROPS" ] && mv -f "$OPROPS.part" "$OPROPS"; }; then
        echo "[hmi-ext] FEHLER bei der Sicherung, nichts geaendert"; rm -f "$OJAR.part" "$OPROPS.part" "$OJAR" "$OPROPS"; exit 1
    fi
    ok "OEM-Dateien gesichert nach jar/oem und config/oem (und mods/bin/hmi-ext/backup)"
fi
# Erst das Jar (neue Klassen allein schaden nicht), dann bundles.properties
if ! { cp "$D/TestInterface-H29.319.115.jar" "$JAR.new" && [ "$(size $JAR.new)" = "$NEW_JAR" ] && mv -f "$JAR.new" "$JAR"; }; then
    echo "[hmi-ext] FEHLER beim Jar, Original bleibt"; rm -f "$JAR.new"; exit 1
fi
if ! { cp "$D/bundles.properties" "$PROPS.new" && [ "$(size $PROPS.new)" = "$NEW_PROPS" ] && mv -f "$PROPS.new" "$PROPS"; }; then
    echo "[hmi-ext] FEHLER bei bundles.properties, stelle Jar zurueck"; rm -f "$PROPS.new"
    cp "$OJAR" "$JAR.new" && mv -f "$JAR.new" "$JAR"; exit 1
fi
sync 2>/dev/null
echo "[hmi-ext] OK: installiert. Wirkt ab dem naechsten Radiostart. Log: mods/log/hmi-ext.log"
exit 0
