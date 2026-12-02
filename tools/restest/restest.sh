#!/bin/sh
# MIB2 Delphi (MST2_EU_VW_P0879D) - Display-Aufloesungstest ueber den Delphi-Schalter in
# libwfdcfg-delphi-j6.so (/home/root/user_timing_yes + /etc/user_timing.cfg).
#
# NUR FLUECHTIG: alles liegt in /ramdisk, die beiden Pfade werden per "ln -sP" nur im
# Prozessmanager eingeblendet. Es wird nichts in Flash, /extbin, /etc oder /home/root
# geschrieben. Keine AP-geschuetzte Datei wird angefasst. Nach jedem Neustart ist alles weg.
#
# Aufruf per SSH (nur im Stand):
#   ksh <karte>/mods/restest/restest.sh status       nur lesen, nichts aendern
#   ksh <karte>/mods/restest/restest.sh 1 [sek]      800x480 eigenes Timing (= Original, prueft nur den Mechanismus)
#   ksh <karte>/mods/restest/restest.sh 2 [sek]      1024x600 @60 (51,2 MHz)
#   ksh <karte>/mods/restest/restest.sh 3 [sek]      1280x720 @60 Reduced Blanking (64,0 MHz)
#   ksh <karte>/mods/restest/restest.sh 4 [sek]      1280x720 @50 Reduced Blanking (53,4 MHz)
#   ksh <karte>/mods/restest/restest.sh 5 [sek]      1280x720 @60 CEA (74,25 MHz, ueber typ. FPD-Link-II-Grenze)
#   ksh <karte>/mods/restest/restest.sh revert       Links entfernen, screen-cda original neu starten
# Dritte Zahl = Startverzoegerung in s (max 600), z. B. "restest.sh 3 30 45": startet nach 45 s.
# [sek] = Haltezeit im Testmodus (Standard 30, max 300), danach automatischer Rueckweg.
# Das Skript laeuft im Hintergrund weiter, auch wenn SSH abbricht.
# Log: <karte>/mods/log/restest.log, Screenshots: <karte>/mods/log/restest-*.bmp
#
# Notausgang: Radio neu starten (Power-Taste lange halten oder Zuendung aus + abschliessen).

ARG=${1:-status}
HOLD=${2:-30}
DELAY=${3:-0}

# Kartenwurzel: aus dem Skriptpfad (<karte>/mods/restest/restest.sh), sonst /ramdisk/sdmods/card
D=${0%/*}; [ "$D" = "$0" ] && D=.
CARD=$(cd "$D/../.." 2>/dev/null && pwd)
if [ -z "$CARD" ] || [ ! -d "$CARD/mods" ]; then
    CARD=$(cat /ramdisk/sdmods/card 2>/dev/null)
fi
if [ -z "$CARD" ] || [ ! -d "$CARD/mods" ]; then
    echo "FEHLER: Kartenwurzel nicht gefunden (Skript bitte von der SD-Karte starten)"
    exit 1
fi
LOGD=$CARD/mods/log
mkdir -p "$LOGD" 2>/dev/null
LOG=$LOGD/restest.log

RUN=/ramdisk/restest
GFX=$RUN/gfx
ORIG_GFX=/extbin/apps/usr/lib/graphics/jacinto6
L_CFG=/etc/user_timing.cfg
L_SW=/home/root/user_timing_yes
BASE_LD=/proc/boot:/extbin/apps/lib:/ifs2:/extbin/apps/usr/lib/graphics:/extbin/apps/usr/lib/graphics/jacinto6
SPLASH_ARGS="-a /persistence/splash/splash.xml -A /extbin/apps/splash/splash_default.xml -z"
SCREENSHOT=/extbin/apps/usr/bin/graphics/screenshot

log() { _l="$(date '+%Y-%m-%d %H:%M:%S' 2>/dev/null) $*"; echo "$_l"; echo "$_l" >>"$LOG"; }

pids_of() {
    pidin ar 2>/dev/null | awk -v n="$1" '{ p=$2; sub(".*/", "", p); if (p == n) printf "%s ", $1 }'
}

slog_dump() {
    log "--- sloginfo (wfdcfg/screen/LVDS, letzte 60) ---"
    sloginfo 2>/dev/null | grep -i -E "wfdcfg|screen|lvds|wfd" | awk '{a[NR%60]=$0} END {for (i=NR+1;i<=NR+60;i++) if ((i%60) in a) print a[i%60]}' >>"$LOG" 2>&1
}

# Timing-Zeilen. Format laut libwfdcfg-delphi-j6.so: Trenner " ,\n\r", Kommentar "#" oder "//",
# port=2 ist LCD1 (1=HDMI, 4=LCD3), Struktur wfdcfg_timing, Flags einzeln.
# Original (eingebaut, Tabelle 0x4110): 33200 kHz 800x480 hsw126 hfp40 hbp88 vsw4 vfp10 vbp31 flags HSYNC|VSYNC
FLAGS="flag=INVERT_HSYNC flag=INVERT_VSYNC"
mode_line() {
    case "$1" in
        1) echo "port=2 clock=33200 hpixels=800 hfp=40 hbp=88 hsw=126 vlines=480 vfp=10 vbp=31 vsw=4 $FLAGS" ;;
        2) echo "port=2 clock=51200 hpixels=1024 hfp=160 hbp=140 hsw=20 vlines=600 vfp=12 vbp=20 vsw=3 $FLAGS" ;;
        3) echo "port=2 clock=64000 hpixels=1280 hfp=48 hbp=80 hsw=32 vlines=720 vfp=3 vbp=13 vsw=5 $FLAGS" ;;
        4) echo "port=2 clock=53350 hpixels=1280 hfp=48 hbp=80 hsw=32 vlines=720 vfp=3 vbp=13 vsw=5 $FLAGS" ;;
        5) echo "port=2 clock=74250 hpixels=1280 hfp=110 hbp=220 hsw=40 vlines=720 vfp=5 vbp=20 vsw=5 $FLAGS" ;;
        *) return 1 ;;
    esac
}
mode_wh() {
    case "$1" in
        1) echo "800 x 480" ;; 2) echo "1024 x 600" ;; 3|5) echo "1280 x 720" ;; 4) echo "1280 x 720" ;;
    esac
}
mode_hz() { case "$1" in 4) echo 50 ;; *) echo 60 ;; esac; }

# Ist der Pfad ein echter Eintrag (nicht unser Link)? Dann nichts tun.
real_exists() {
    [ -e "$1" ] || return 1
    ls -l "$1" 2>/dev/null | grep -q -- "-> $RUN/" && return 1
    return 0
}

remove_links() {
    for p in $L_CFG $L_SW; do
        if ls -l "$p" 2>/dev/null | grep -q -- "-> $RUN/"; then
            rm "$p" && log "Link entfernt: $p" || log "FEHLER: Link $p nicht entfernbar"
        fi
    done
}

stop_screen() {
    OLD=$(pids_of screen-cda)
    log "screen-cda vorher: [$OLD]"
    [ -z "$OLD" ] && return 0
    slay -Q screen-cda >/dev/null 2>&1
    i=0
    while [ $i -lt 10 ] && [ -n "$(pids_of screen-cda)" ]; do sleep 1; i=$((i+1)); done
    if [ -n "$(pids_of screen-cda)" ]; then
        log "screen-cda reagiert nicht auf SIGTERM, sende SIGKILL"
        slay -Q -s KILL screen-cda >/dev/null 2>&1
        sleep 2
    fi
    log "screen-cda beendet: jetzt [$(pids_of screen-cda)]"
}

start_screen() { # $1 = GRAPHICS_ROOT
    if [ "$1" = "$ORIG_GFX" ]; then LDP=$BASE_LD; else LDP=$1:$BASE_LD; fi
    log "starte screen-cda mit GRAPHICS_ROOT=$1"
    GRAPHICS_ROOT=$1 LD_LIBRARY_PATH=$LDP on -p 11 screen-cda $SPLASH_ARGS </dev/null >>"$LOG" 2>&1 &
    i=0
    while [ $i -lt 15 ] && [ ! -e /dev/name/local/screen-cda ]; do sleep 1; i=$((i+1)); done
    if [ -e /dev/name/local/screen-cda ]; then
        log "screen-cda laeuft nach ${i}s, PID [$(pids_of screen-cda)]"
        return 0
    fi
    log "FEHLER: screen-cda nach 15 s nicht da"
    return 1
}

shot() {
    [ -x $SCREENSHOT ] || return 0
    ( cd "$LOGD" && $SCREENSHOT -display=2 -file=restest-$1.bmp >>"$LOG" 2>&1 ) &
    SP=$!; sleep 5; kill $SP 2>/dev/null
    [ -f "$LOGD/restest-$1.bmp" ] && log "Screenshot: mods/log/restest-$1.bmp ($(ls -l $LOGD/restest-$1.bmp | awk '{print $5}') Bytes)"
}

status() {
    log "===== restest status (Karte $CARD) ====="
    log "developer=$([ -f /tmp/developer ] && echo ja || echo nein) runmode=${SYSTEM_RUNMODE:-normal}"
    log "screen-cda PIDs: [$(pids_of screen-cda)]"
    for p in $(pids_of screen-cda); do pidin -p $p arg 2>/dev/null >>"$LOG"; pidin -p $p env 2>/dev/null | grep -E "GRAPHICS_ROOT|LD_LIBRARY_PATH" >>"$LOG"; done
    log "$L_CFG: $(ls -l $L_CFG 2>&1)"
    log "$L_SW: $(ls -l $L_SW 2>&1)"
    log "/home/root/delphi_pag_abt_yes: $(ls -l /home/root/delphi_pag_abt_yes 2>&1)"
    log "graphics.conf video-mode: $(grep video-mode $ORIG_GFX/graphics.conf 2>&1)"
    log "HMI/AA: $(pidin ar 2>/dev/null | grep -i -E 'j9|hmi|AndroidAuto ' | awk '{print $2}' | tr '\n' ' ')"
    slog_dump
}

prepare() { # $1 = Modus
    LINE=$(mode_line "$1") || { log "FEHLER: unbekannter Modus $1"; return 1; }
    if real_exists $L_CFG || real_exists $L_SW; then
        log "ABBRUCH: $L_CFG oder $L_SW existiert bereits als echte Datei. Nichts geaendert."
        return 1
    fi
    remove_links
    rm -rf $RUN; mkdir -p $GFX || { log "FEHLER: $GFX nicht anlegbar"; return 1; }
    {
        echo "# restest Modus $1 (fluechtig, /ramdisk)"
        echo "$LINE"
    } >$RUN/user_timing.cfg
    : >$RUN/user_timing_yes
    # Eigener GRAPHICS_ROOT: Links auf alle Originaldateien, nur graphics.conf geaendert
    for f in $ORIG_GFX/*; do
        b=${f##*/}
        [ "$b" = graphics.conf ] && continue
        ln -s $f $GFX/$b
    done
    WH=$(mode_wh "$1"); HZ=$(mode_hz "$1")
    awk -v m="video-mode = $WH @ $HZ" '/^[ \t]*video-mode[ \t]*=/ { sub(/video-mode.*/, m) } { print }' $ORIG_GFX/graphics.conf >$GFX/graphics.conf
    log "user_timing.cfg: $LINE"
    log "graphics.conf neu: $(grep video-mode $GFX/graphics.conf)"
    if ! grep -q "video-mode = $WH @ $HZ" $GFX/graphics.conf; then
        log "FEHLER: video-mode nicht ersetzt"; return 1
    fi
    ln -sP $RUN/user_timing.cfg $L_CFG || { log "FEHLER: ln -sP $L_CFG"; remove_links; return 1; }
    ln -sP $RUN/user_timing_yes $L_SW || { log "FEHLER: ln -sP $L_SW"; remove_links; return 1; }
    log "Links: $(ls -l $L_CFG 2>&1) | $(ls -l $L_SW 2>&1)"
    return 0
}

revert() {
    log "--- Rueckweg ---"
    remove_links
    stop_screen
    start_screen $ORIG_GFX
    slog_dump
    log "Rueckweg fertig. Fuer eine saubere HMI bitte das Radio neu starten."
}

run_test() { # $1 = Modus
    log "===== restest Modus $1, Haltezeit ${HOLD}s (Karte $CARD) ====="
    status
    prepare "$1" || { log "Vorbereitung fehlgeschlagen, keine Aenderung am Grafikstack"; return 1; }
    stop_screen
    if start_screen $GFX; then
        sleep 3
        slog_dump
        GEARS=/extbin/apps/usr/bin/graphics/gles2-gears
        GP=""
        WHN=$(mode_wh "$1" | awk '{print $1 "x" $3}')
        PAT=$D/pattern-$WHN.png
        IVSRC=""
        for c in /extbin/apps/bin/oem/iv /extbin/apps/bin/iv; do [ -x $c ] && [ -z "$IVSRC" ] && IVSRC=$c; done
        if [ -f "$PAT" ] && [ -n "$IVSRC" ] && [ ! -f "$CARD/mods/RES_GEARS" ]; then
            cp $IVSRC $RUN/rtview && chmod 755 $RUN/rtview && cp "$PAT" $RUN/pattern.png
            GRAPHICS_ROOT=$GFX LD_LIBRARY_PATH=$GFX:$BASE_LD $RUN/rtview -bg=black -z=255 -size=-1,-1 -file=$RUN/pattern.png </dev/null >>"$LOG" 2>&1 &
            GP=$!
            log "Testbild: $PAT per $IVSRC (PID $GP): 1px-Streifen/Schachbrett, roter 1px-Rahmen, gruenes Kreuz"
        elif [ -x $GEARS ]; then
            GRAPHICS_ROOT=$GFX LD_LIBRARY_PATH=$GFX:$BASE_LD $GEARS </dev/null >>"$LOG" 2>&1 &
            GP=$!
            log "Testbild: gles2-gears gestartet (PID $GP), sollte drehende Zahnraeder zeigen"
        fi
        log "TEST LAEUFT: Display jetzt beobachten (Splash/HMI sichtbar? Bild verzerrt, dunkel, flackert?)"
        sleep $HOLD
        [ -n "$GP" ] && kill $GP 2>/dev/null
        slay -f -Q rtview >/dev/null 2>&1
        slog_dump
    else
        log "Start mit Testmodus fehlgeschlagen"
    fi
    revert
}

case "$HOLD" in *[!0-9]*|"") HOLD=30 ;; esac
case "$DELAY" in *[!0-9]*|"") DELAY=0 ;; esac
[ "$DELAY" -gt 600 ] && DELAY=600
[ "$HOLD" -gt 300 ] && HOLD=300

case "$ARG" in
    status) status ;;
    revert) ( revert ) </dev/null >/dev/null 2>&1 & echo "Rueckweg laeuft im Hintergrund, Log: $LOG" ;;
    1|2|3|4|5)
        if [ "$SYSTEM_RUNMODE" = "swdl" ]; then echo "SWDL-Modus, Abbruch"; exit 1; fi
        ( [ "$DELAY" -gt 0 ] && { log "Startverzoegerung ${DELAY}s"; sleep $DELAY; }; run_test "$ARG" ) </dev/null >/dev/null 2>&1 &
        echo "Test Modus $ARG startet in ${DELAY}s (PID $!), Haltezeit ${HOLD}s, danach automatischer Rueckweg."
        echo "Log: $LOG   (mitlesen: tail fehlt, also: cat $LOG)"
        ;;
    *) awk 'NR>=2 && NR<=25' "$0"; exit 1 ;;
esac
exit 0
