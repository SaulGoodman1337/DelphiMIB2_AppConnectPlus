#!/bin/sh
# Einstieg fuer den OEM-SD-Hook in /ffs/etc/rc (nur wenn /tmp/developer existiert).
# Aufruf durch rc: /sdc1/delphi.sh /sdc1/   (bzw. /sdc2)
# Aendert nichts im Flash oder auf /extbin. Alles liegt danach nur im RAM.
#
# v2 (2026-12-02, aa-flash): Pakete aus der AA-Fahrzeug-App und Rueckfall.
#   <Karte>/aaflash/up_<id>/      von der App hochgeladenes Paket (ZIP-Inhalt),
#                                 gilt erst mit der Datei READY als vollstaendig
#   <Karte>/aaflash/old/          vorheriger Stand (alles, was ersetzt wurde)
#   <Karte>/aaflash/TRIAL, tries  Probelauf nach dem Einspielen, Startzaehler
#   <Karte>/aaflash/ROLLBACK      von der App angefordert: beim Start zurueck
#   <Karte>/mods/log/flash.log    Protokoll
# v2.1 (2026-12-07): flash.log per echo statt printf (printf fehlt auf dem Radio, vorher kamen
#   die Zeilen nie an), Zeile nach boot.sh je Probelauf-Start, Hinweis bei App-Bestaetigung.
# Ablauf bei jedem Start, bevor boot.sh laeuft:
#   1. fertiges Paket vorhanden: jede Datei/jeder Ordner der Kartenwurzel, den
#      das Paket enthaelt, wandert nach aaflash/old, das Paket an seine Stelle
#      (mods/log bleibt erhalten). Danach Probelauf (TRIAL, tries=0).
#   2. Probelauf: tries + 1. Erreicht dieser Start nicht 150 s nach boot.sh,
#      zaehlt der naechste Start weiter. Ab dem 4. Start ohne Erfolg (oder bei
#      ROLLBACK, oder wenn mods/boot.sh fehlt) kommt aaflash/old zurueck
#      (Reboot-Schleife -> alte Version).
#   3. 150 s nach boot.sh gilt der Start als gut: TRIAL wird geloescht.
#   Unvollstaendige Uploads (ohne READY) werden beim Start geloescht.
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
        echo 0 > "$FL/tries"
        : > "$FL/TRIAL"
        rm -f "$FL/ROLLBACK"
        flog "Paket aktiv, Probelauf beginnt (alte Version in aaflash/old)"
    fi
    for d in "$FL"/up_*; do
        [ -d "$d" ] || continue
        rm -rf "$d"
        flog "unvollstaendiger Upload ${d##*/} geloescht"
    done
    if [ -f "$FL/TRIAL" ] || [ -f "$FL/ROLLBACK" ]; then
        t=$(cat "$FL/tries" 2>/dev/null)
        case "$t" in ""|*[!0-9]*) t=0 ;; esac
        t=$((t + 1))
        echo $t > "$FL/tries"
        if [ -f "$FL/ROLLBACK" ] || [ $t -gt 3 ] || [ ! -f "$SD/mods/boot.sh" ]; then
            if [ -d "$FL/old" ]; then
                if [ -f "$FL/ROLLBACK" ]; then flog "Rueckfall angefordert (App):"
                elif [ ! -f "$SD/mods/boot.sh" ]; then flog "neue Version ohne mods/boot.sh: Rueckfall auf die alte Version:"
                else flog "Start $t ohne erfolgreichen Lauf: Rueckfall auf die alte Version:"; fi
                swap_in "$FL/old" "$FL/bad.tmp"
                rm -rf "$FL/old" "$FL/bad" 2>/dev/null
                mv "$FL/bad.tmp" "$FL/bad"
                flog "alte Version aktiv, verworfene Version in aaflash/bad"
            else
                flog "Rueckfall noetig, aber aaflash/old fehlt"
            fi
            rm -f "$FL/TRIAL" "$FL/ROLLBACK" "$FL/tries"
        else
            flog "Probelauf Start $t von 3"
        fi
    fi
fi

[ -f "$SD/mods/boot.sh" ] || { [ -f $FLP ] && mkdir -p "$SD/mods/log" 2>/dev/null && cat $FLP >> "$SD/mods/log/flash.log"; exit 3; }
mkdir -p "$SD/mods/log" 2>/dev/null
if [ -f $FLP ]; then
    cat $FLP >> "$SD/mods/log/flash.log" && rm -f $FLP
fi
ksh "$SD/mods/boot.sh" "$SD" >>"$SD/mods/log/boot.log" 2>&1
RC=$?
if [ -f "$FL/TRIAL" ]; then
    T0=$(cat "$FL/tries" 2>/dev/null)
    echo "$(date '+%Y-%m-%d %H:%M:%S' 2>/dev/null) Probelauf Start ${T0:-?}: boot.sh fertig (rc=$RC), Bestaetigung in 150 s" >> "$SD/mods/log/flash.log"
    ( sleep 150
      if [ -f "$FL/TRIAL" ]; then
          rm -f "$FL/TRIAL" "$FL/tries"
          echo "$(date '+%Y-%m-%d %H:%M:%S' 2>/dev/null) Probelauf erfolgreich (150 s nach boot.sh, Start ${T0:-?}), neue Version bleibt" >> "$SD/mods/log/flash.log"
      else
          echo "$(date '+%Y-%m-%d %H:%M:%S' 2>/dev/null) Probelauf war nach 150 s schon beendet (in der App bestaetigt oder Rueckfall angefordert)" >> "$SD/mods/log/flash.log"
      fi ) >/dev/null 2>&1 &
fi
exit $RC
