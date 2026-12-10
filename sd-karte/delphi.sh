#!/bin/sh
# Einstieg fuer den OEM-SD-Hook in /ffs/etc/rc (nur wenn /tmp/developer existiert).
# Aufruf durch rc: /sdc1/delphi.sh /sdc1/   (bzw. /sdc2)
# Aendert nichts im Flash oder auf /extbin. Alles liegt danach nur im RAM.
#
# v3 (2026-12-09): Pakete aus der AppConnect+ App einspielen, OHNE Probelauf und Rollback (Daniel 09.12.:
#   das Zurueckgehen auf einen alten Stand macht die App durch Einspielen eines aelteren Pakets).
#   <Karte>/aaflash/up_<id>/      von der App hochgeladenes Paket (ZIP-Inhalt),
#                                 gilt erst mit der Datei READY als vollstaendig
#   <Karte>/aaflash/old/          vorheriger Stand (alles, was ersetzt wurde), nur zur Handarbeit am PC,
#                                 wird beim naechsten Einspielen ersetzt
#   <Karte>/mods/log/flash.log    Protokoll
# v2.1 (2026-12-07): flash.log per echo statt printf (printf fehlt auf dem Radio).
# Ablauf bei jedem Start, bevor boot.sh laeuft:
#   1. fertiges Paket vorhanden: jede Datei/jeder Ordner der Kartenwurzel, den
#      das Paket enthaelt, wandert nach aaflash/old, das Paket an seine Stelle
#      (mods/log bleibt erhalten).
#   2. Unvollstaendige Uploads (ohne READY) werden beim Start geloescht.
# Das Skript laeuft aus einer RAM-Kopie, damit es sich selbst ersetzen kann.
case "$1" in
    /sdc1|/sdc1/) SD=/sdc1 ;;
    /sdc2|/sdc2/) SD=/sdc2 ;;
    *) exit 2 ;;
esac
case "$0" in
    /ramdisk/*) ;;
    *) if cp "$0" /ramdisk/delphi-run.sh 2>/dev/null; then exec ksh /ramdisk/delphi-run.sh "$@"; fi ;;
esac
# rc zeigt vor dem Skript ein blaues und danach ein gruenes/rotes Bild (iv).
# Abschalten laesst sich das ohne Systemaenderung nicht, aber sofort schliessen:
if [ -f "$SD/mods/config/schalter/HIDE_STATUS" ]; then
    ( i=0; while [ $i -lt 45 ]; do slay -f -Q iv >/dev/null 2>&1; sleep 1; i=$((i+1)); done ) &
fi

FL=$SD/aaflash
# Protokoll fuer mods/log/flash.log. Zuerst in eine RAM-Datei, weil mods/log waehrend swap_in
# kurz in aaflash/old bzw. bad liegt. NUR echo: printf gibt es auf dem Radio nicht (ksh hat es
# nicht eingebaut, /bin/printf fehlt). v2 hat den Puffer bis 07.12.2026 mit printf geschrieben,
# daher fehlte jede Zeile ausser der echo-Zeile der 150-s-Subshell (Befund 07.12.2026).
FLP=/ramdisk/flash-pending.log
rm -f $FLP 2>/dev/null
flog() { echo "$(date '+%Y-%m-%d %H:%M:%S' 2>/dev/null) $*" >> $FLP; }
# $1 = Quelle (Ordner mit Eintraegen der Kartenwurzel), $2 = Sicherung
swap_in() {
    rm -rf "$2" 2>/dev/null
    mkdir -p "$2"
    for e in "$1"/* "$1"/.[!.]*; do
        [ -e "$e" ] || continue
        n=${e##*/}
        case "$n" in READY|aaflash|AAFLASH) continue ;; esac
        if [ -e "$SD/$n" ]; then mv "$SD/$n" "$2/$n" || flog "FEHLER mv $SD/$n"; fi
        mv "$e" "$SD/$n" || flog "FEHLER mv $e"
        flog "  $n"
    done
    # Protokolle bleiben auf der Karte, egal welcher Stand gilt
    if [ -d "$2/mods/log" ]; then
        rm -rf "$SD/mods/log" 2>/dev/null
        mkdir -p "$SD/mods"
        mv "$2/mods/log" "$SD/mods/log" || flog "FEHLER mods/log zurueck"
    fi
    # Zur Laufzeit gelernte Positionen der HMI-Erweiterung (aakeys Autostart der Car-App) bleiben erhalten
    if [ -f "$2/mods/config/aakeys-launch.txt" ] && [ -d "$SD/mods/config" ] && [ ! -f "$SD/mods/config/aakeys-launch.txt" ]; then
        cp "$2/mods/config/aakeys-launch.txt" "$SD/mods/config/aakeys-launch.txt" 2>/dev/null || flog "FEHLER aakeys-launch.txt zurueck"
    fi
}
if [ -d "$FL" ]; then
    NEW=""
    for d in "$FL"/up_*; do [ -f "$d/READY" ] && NEW=$d; done
    if [ -n "$NEW" ]; then
        flog "Paket ${NEW##*/} wird eingespielt:"
        swap_in "$NEW" "$FL/old.tmp"
        rm -rf "$NEW" 2>/dev/null   # nur noch READY uebrig, kein "unvollstaendiger Upload"
        rm -rf "$FL/old" 2>/dev/null
        mv "$FL/old.tmp" "$FL/old"
        flog "Paket aktiv (alte Version in aaflash/old)"
    fi
    for d in "$FL"/up_*; do
        [ -d "$d" ] || continue
        rm -rf "$d"
        flog "unvollstaendiger Upload ${d##*/} geloescht"
    done
    # Reste des frueheren Probelaufs/Rueckfalls (v2) aufraeumen
    rm -rf "$FL/TRIAL" "$FL/tries" "$FL/ROLLBACK" "$FL/bad" "$FL/bad.tmp" 2>/dev/null
fi

[ -f "$SD/mods/boot.sh" ] || { [ -f $FLP ] && mkdir -p "$SD/mods/log" 2>/dev/null && cat $FLP >> "$SD/mods/log/flash.log"; exit 3; }
mkdir -p "$SD/mods/log" 2>/dev/null
if [ -f $FLP ]; then
    cat $FLP >> "$SD/mods/log/flash.log" && rm -f $FLP
fi
ksh "$SD/mods/boot.sh" "$SD" >>"$SD/mods/log/boot.log" 2>&1
exit $?
