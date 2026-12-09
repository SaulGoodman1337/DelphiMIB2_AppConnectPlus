#!/bin/ksh
# AA-Mods-Menue im Green Engineering Menu (GEM) des Radios.
#
# Aufruf durch GEM (Eintraege der Seite "AA-Mods", Datei zz_AA-Mods.esd) oder per SSH:
#   menu.sh status                 Variante, Einstellungen, Protokoll, AA-Prozess anzeigen
#   menu.sh variant <RCn-Name|OEM> AA-Variante waehlen (Karte + RAM-Kopie)
#   menu.sh set <schluessel> <wert> Wert in mods/config/aa.cfg setzen (nur erlaubte Werte)
#   menu.sh unset <schluessel>     Wert auskommentieren (eingebauter Standard gilt)
#   menu.sh ident google|vw        Kennung gegenueber dem Telefon
#   menu.sh proto off|62    AA-Protokoll (gepatchte libautoreceiver 6.2 im RAM, nur mit Starter v8)
#   menu.sh defaults               stabile Werte (am Radio bestaetigt, RC17 copy=3)
#   menu.sh btflush               Bluetooth-Kopplung/WLAN-Netze jetzt sichern (PersShell -f)
#   menu.sh readhw chipid          Chip-ID jetzt einmal lesen (nur manuell, nur lesend)
#   menu.sh switch <NAME> on|off   Schalter in mods/ (DUMPER, WATCH, ENABLE_SSH, HIDE_STATUS, ...)
#   menu.sh log crash|boot|menu|car|gps|bt|aa6  Ende eines Logs anzeigen
#   menu.sh net                    WLAN-/USB-Adressen und SSH-Zustand
#   menu.sh ssh start|stop         Dropbear jetzt starten/stoppen (nur bis zum Neustart)
#   menu.sh nav test 0|1|2         Kombi-Pfeiltest der HMI-Erweiterung (mods/config/aanav.cfg)
#   menu.sh nav dir_cw 0|1         Pfeilrichtung im Kombi spiegeln
#   menu.sh nav leave 0|1          nach Zielfuehrungsende Navi-Seite im Kombi verlassen (Test)
#   menu.sh nav resend 0|1         Kombi-Pfeil alle 3 s erneut senden (sonst nur bei Aenderung)
#   menu.sh nav predict 0|1        Entfernung zwischen AA-Meldungen mit GPS-Tempo herunterzaehlen
#   menu.sh nav rb_guess 0|1       Kreisverkehr ohne Winkel: 0 neutrales Symbol + Ausfahrtnummer, 1 Richtung raten
#   menu.sh nav dest 0|1           Entfernung/Restzeit zum Ziel im Kombi (AA 1.7)
#   menu.sh nav force_rg 0|1       Kombi-Zielfuehrung "aktiv" melden ohne Navi-Kartendaten (sonst Kompass)
#   menu.sh wlanign on|off|status  WLAN ohne Zuendung (mods/bin/wlanign, Schalter WLAN_NO_IGNITION)
#   menu.sh switch GST_PROBE on|off GStreamer-Probe (mods/bin/gst), Messung beim naechsten Start
#   menu.sh btwb status|dts         Bluetooth-Telefonie: Breitband ab Werk, Monitor (btaudio v2), dts = Telefon-Trace sichern
#   menu.sh car show 0|1|2         Fahrzeugwerte in der MFA (mods/config/aacar.cfg): aus|immer|abwechselnd
#   menu.sh car test 0|1|2         MFA-Testbild: aus|Lineal|Zeichentest
#   menu.sh car log 0|1            Fahrzeugwerte-Logger (mods/log/aacar.log)
#   menu.sh car phone 0|1          Werteliste statt Favoriten im Kombi-Telefonmenue
#   menu.sh keys remap 0|1         Tasten-Umbelegung (mods/config/aakeys.cfg), 0 = nur Logger
#   menu.sh keys log 0|1           Tasten-Logger (mods/log/aakeys.log)
#   menu.sh keys comp on|off       Komponente aakeys ganz an/aus (mods/config/schalter/HMI_OFF_aakeys.Component, ab Neustart)
#   menu.sh app on|off             AA-Fahrzeug-App (Schalter ENABLE_AAAPP, WLAN-Bruecke sofort an/aus)
#   menu.sh app status|rdk 0|1     Status der Bruecke / Reifendruck-SET aus der App erlauben (mods/aaapp.cfg)
#   menu.sh app pan 0|1            Verbindung zur App: 1 = Bluetooth-PAN (Handy-Tethering), 0 = nur WLAN
#   menu.sh app cmd pan_connect|bt_info   Befehl an die hmi-ext-Komponente aaapp (Antwort im GEM)
#   menu.sh keys rule <T:K> on|off einzelne Regel in mods/config/aakeys.cfg an/aus (z. B. 4:50, *:1)
#   menu.sh touch abt|log 0|1      aatouch: ABT-Anpassung bei AA / Einzelzeilen (mods/config/aatouch.cfg)
#   menu.sh touch beep 0|1         aatouch: VW-Klickton bei jeder Beruehrung in Android Auto (Wunsch 6)
#   menu.sh touch drag_pct|mclick_pct 100|50|25   ABT Drag-Schritt / Mehrfachklick-Zeit bei AA
#   menu.sh touch summary | comp on|off           Zusammenfassung aatouch.log / Komponente an/aus
#   menu.sh sound set|log 0|1      aasound: Sound-Menue aus der App aendern erlauben / Log (mods/config/aasound.cfg)
#   menu.sh sound comp on|off      Komponente aasound an/aus (mods/config/schalter/HMI_OFF_aasound.Component, ab Neustart)
#   menu.sh notif on|popup|app 0|1 aanotif: Benachrichtigungen/Playlist aus AppConnect+ in der MFA (mods/config/aanotif.cfg)
#   menu.sh notif secs 4|8|15      Popup-Dauer; notif width 0|20|24|30 Zeilenumbruch; notif log 0|1|2
#   menu.sh notif comp on|off      Komponente aanotif an/aus (mods/config/schalter/HMI_OFF_aanotif.Component, ab Neustart)
#   menu.sh setup set|log|on 0|1   aasetup: VW-Fahrzeugmenue aus der AA-App "Fahrzeug-Einstellungen" (mods/config/aasetup.cfg)
#   menu.sh setup comp on|off      Komponente aasetup an/aus (mods/config/schalter/HMI_OFF_aasetup.Component, ab Neustart)
#   menu.sh keys long 0|1          1 = langer Druck auf eine umbelegte Taste = Original-VW-Funktion
#   menu.sh cp set|unset <k> [v]   CarPlay-Einstellung in mods/config/cp.cfg (fps video vsync buffers copy prio rxprio profile)
#   menu.sh cp enable on|off       CarPlay-Mods (Schalter ENABLE_CP)
#   menu.sh cp install|uninstall   CarPlay-Starter beim naechsten Start installieren/entfernen
#   menu.sh cp restart [force]     CarPlay neu starten (liest mods/bin/cp neu; force: auch mit iPhone)
#   menu.sh cp status              CarPlay-Zustand
#   menu.sh restart [force]        Android Auto neu starten (force: auch mit Telefon)
#   menu.sh rvc show [s]|start|down|stop|status|set <k> <v>   Rueckfahrkamera dynamische Linien (mods/bin/rvcdyn, Stufe 2 nativ)
#   menu.sh backup start fs0 [neu] Backup fs0 + /ffs auf die Karte (mods/bin/backup, nur lesend); exists: liegt ein Dump?
#   menu.sh backup status|verify|list|check|exists   Fortschritt, letztes Backup pruefen, Liste, Platz
#   menu.sh reboot                 Radio jetzt neu starten (mods/bin/reboot/reboot.sh, VIPCmd tdev r 4)
#   menu.sh gen                    GEM-Seite neu erzeugen (macht boot.sh beim Start)
#   menu.sh catalog                dieselben Seiten maschinenlesbar (AA-Fahrzeug-App, aaappd):
#                                    p|<Seite>   i|<Text>|<aktuell>|<Wahl>=<args>;...   a|<Text>|<args>   n|<Hinweis>
#
# Liegt beim Start als RAM-Kopie in /ramdisk/sdmods/menu/ (boot.sh). Die Karte wird
# ueber /ramdisk/sdmods/card gefunden, ohne festen /sdcN-Pfad. Aendert nur Dateien auf
# der Karte (mods/) und in /ramdisk; keine AP-geschuetzte Datei, nichts in /extbin.
# Zero-Copy (copy=4) ab RC19 waehlbar (Wunsch Daniel 30.11.2026). Bekannt: Absturz in Fahrt mit RC19/RC21.
RUN=/ramdisk/sdmods
MD=$RUN/menu
ME=$MD/menu.sh
ESD=$MD/zz_AA-Mods.esd
BIN=/extbin/apps/bin
PROCBOOT=/proc/boot
AA_MIN=400000      # Mindestgroesse einer AndroidAuto-Variante
OEMSIZE=482967     # AndroidAuto OEM (P0879D)
LIBSIZE=1621327    # libautoreceiver.so.1.v6/v7

fsize() { { ls -lL "$1" 2>/dev/null || ls -l "$1" 2>/dev/null; } | awk '{print $5; exit}'; }
pids_of() {
    pidin ar 2>/dev/null | awk -v n="$1" '{ p=$2; sub(".*/", "", p); if (p == n) printf "%s ", $1 }'
}
aoa_active() {
    lsusb 2>/dev/null | awk '$1=="Vendor"{v=tolower($3)} $1=="Product"{p=tolower($3); if (v=="0x18d1" && p ~ /^0x2d0[0-5]$/) f=1} END{exit f?0:1}'
}
log() { [ -d "$M/log" ] && echo "$(date '+%Y-%m-%d %H:%M:%S' 2>/dev/null) [menu] $*" >> $M/log/menu.log 2>/dev/null; }
say() { echo "$*"; log "$*"; }
pending() { : > $MD/pending 2>/dev/null; }
starter_on() { [ -f $BIN/AndroidAuto.oem ] && grep -q "SD-Overlay Starter" $BIN/AndroidAuto 2>/dev/null; }

# Kartenwurzel: von boot.sh/Starter in $RUN/card, sonst die Karte mit mods/bin/menu suchen
SD=""
[ -f $RUN/card ] && read SD < $RUN/card
if [ -z "$SD" ] || [ ! -d "$SD/mods" ]; then
    SD=""
    for c in /sdc0 /sdc1 /sdc2 /sdc3; do
        [ -f $c/mods/bin/menu/menu.sh ] && { SD=$c; break; }
    done
fi
M=$SD/mods; XCFG=$M/config; XSW=$M/config/schalter; XBIN=$M/bin
CFG=$XCFG/aa.cfg

# Selbst-Update: Wurde die Karte im Betrieb neu bespielt, ist die RAM-Kopie veraltet und
# neue Menuepunkte fehlen bis zum naechsten Radiostart. Dann RAM-Kopie ersetzen, neu starten
# (danach erzeugt der Aufruf die GEM-Seite mit dem neuen Stand).
if [ -z "$MENU_REEXEC" ] && [ "$0" = "$ME" ] && [ -f $XBIN/menu/menu.sh ]; then
    # kein cksum auf dem Radio: Groesse + einfache Pruefsumme per awk
    _h() { awk '{ n = length($0); s = (s * 31 + n + NR) % 1000000007; c += n } END { print NR, c, s }' 2>/dev/null < "$1"; }
    _a=$(_h $XBIN/menu/menu.sh); _b=$(_h $ME)
    if [ -n "$_a" ] && [ "$_a" != "$_b" ] && cp $XBIN/menu/menu.sh $ME.part 2>/dev/null && chmod 755 $ME.part && mv -f $ME.part $ME; then
        log "menu.sh von der Karte neu geladen (Karte im Betrieb aktualisiert)"
        MENU_REEXEC=1; export MENU_REEXEC
        exec ksh $ME "$@"
    fi
fi

need_card() {
    [ -n "$SD" ] && [ -d "$XBIN/aa" ] && return 0
    echo "FEHLER: SD-Karte mit mods/bin/aa nicht gefunden. Karte stecken und Radio neu starten."
    exit 1
}

# ---------- aa.cfg ----------
# erster aktiver Wert eines Schluessels auf der Karte (leer = nicht gesetzt)
cfg_get() {
    [ -f "$CFG" ] || return 0
    awk -v k="$1" '{ sub(/\r$/, ""); t=$0; sub(/^[ \t]+/, "", t)
        if (t ~ "^" k "[ \t]*=") { v=substr(t, index(t, "=")+1); sub(/^[ \t]+/, "", v); sub(/[ \t]+$/, "", v); print v; exit } }' "$CFG"
}

# cfg_edit <schluessel> <wert> set|unset: ein aktiver Eintrag bleibt, Doppelte werden
# auskommentiert; fehlt er, wird ein auskommentiertes Beispiel "#k=" aktiviert oder
# die Zeile angehaengt. Kommentare und Windows-Zeilenenden bleiben erhalten.
cfg_edit() {
    need_card
    [ -f "$CFG" ] || : > "$CFG"
    awk -v k="$1" -v v="$2" -v mode="$3" '
    function act(t) { return t ~ ("^" k "[ \t]*=") }
    function com(t) { return t ~ ("^#[ \t]*" k "[ \t]*=") }
    FNR == NR { l=$0; sub(/\r$/, "", l); sub(/^[ \t]+/, "", l)
                if (act(l)) has=1; else if (!cl && com(l)) cl=FNR
                if ($0 ~ /\r$/) crlf=1
                next }
    { l=$0; cr=""; if (sub(/\r$/, "", l)) cr="\r"; t=l; sub(/^[ \t]+/, "", t)
      if (act(t)) {
          if (mode == "set" && !done) { print k "=" v cr; done=1 }
          else print "#" t cr
          next }
      if (mode == "set" && !has && FNR == cl) { print k "=" v cr; done=1; next }
      print $0 }
    END { if (mode == "set" && !done) print k "=" v (crlf ? "\r" : "") }
    ' "$CFG" "$CFG" > "$CFG.part" || { rm -f "$CFG.part"; echo "FEHLER: aa.cfg nicht schreibbar"; return 1; }
    cp "$CFG" "$CFG.bak" 2>/dev/null
    mv -f "$CFG.part" "$CFG" || { echo "FEHLER: aa.cfg nicht ersetzt"; return 1; }
    sync 2>/dev/null
    [ -n "$NORAM" ] || cfg_ram
}

# bereinigte RAM-Kopie fuer AndroidAuto (wie Starter/boot.sh)
cfg_ram() {
    [ -f "$CFG" ] || return 0
    mkdir -p $RUN 2>/dev/null
    if [ -f $XBIN/starter/cfg2ram.awk ]; then
        awk -v sd="$SD" -f $XBIN/starter/cfg2ram.awk "$CFG" > $RUN/aa.cfg.part && mv -f $RUN/aa.cfg.part $RUN/aa.cfg
    else
        cp "$CFG" $RUN/aa.cfg
    fi
}

# ---------- Varianten ----------
# alle Varianten auf der Karte, nach Nummer absteigend: "<nr> <name>"
variants() {
    for f in $XBIN/aa/AndroidAuto.RC*; do
        [ -f "$f" ] || continue
        n=${f##*/AndroidAuto.}
        case "$n" in RC[0-9]*-*) ;; *) continue ;; esac
        case "$n" in *[!A-Za-z0-9_.-]*) continue ;; esac
        [ "$(fsize $f)" -ge $AA_MIN ] 2>/dev/null || continue
        nr=${n#RC}; nr=${nr%%[!0-9]*}
        echo "$nr $n"
    done | awk '{ nr[NR]=$1; nm[NR]=$2 } END { for (i=1; i<=NR; i++) for (j=i+1; j<=NR; j++)
        if (nr[j]+0 > nr[i]+0) { t=nr[i]; nr[i]=nr[j]; nr[j]=t; t=nm[i]; nm[i]=nm[j]; nm[j]=t }
        for (i=1; i<=NR; i++) print nr[i], nm[i] }'
}

# Variante, die der Starter beim naechsten Start von der Karte nimmt (gleiche Regel)
card_variant() {
    [ -f $XSW/ENABLE_AA ] || { echo OEM; return; }
    V=""; best=0
    for sw in $XSW/AA_RC*; do
        [ -f "$sw" ] || continue
        n=${sw##*/AA_RC}
        case "$n" in ""|*[!0-9]*) continue ;; esac
        [ "$n" -gt "$best" ] || continue
        for f in $XBIN/aa/AndroidAuto.RC$n-*; do
            [ -f "$f" ] && { best=$n; V=${f##*/AndroidAuto.}; break; }
        done
    done
    [ -n "$V" ] || V=RC7-Pipeline
    echo $V
}

# Nummer einer Variante (RC21-NavRoute -> 21, OEM -> 0)
vnum() { case "$1" in RC[0-9]*) n=${1#RC}; echo ${n%%[!0-9]*} ;; *) echo 0 ;; esac; }

# ab welcher Variante ein aa.cfg-Schluessel wirkt
key_min() {
    case "$1" in
    dpi|credits|fps|make|model|hu_make|hu_model) echo 8 ;;
    profile) echo 9 ;; navtrace) echo 10 ;; phonetrace) echo 11 ;;
    copy) echo 16 ;; vsync|buffers|prio) echo 17 ;; media) echo 20 ;; rxprio) echo 25 ;; afocus) echo 26 ;; gps) echo 28 ;; bt) echo 29 ;;
    touch|touch_to|ui|ui_l|ui_t|ui_r|ui_b|ui_theme|ui_hide|myou|guid48|bye) echo 31 ;; radio) echo 32 ;; cmedia) echo 33 ;; huui) echo 35 ;; trace) echo 36 ;; vr_media|ping_to|fuel|car_name) echo 37 ;; gps_lead|gps_rate|phone_gps|nav_back) echo 38 ;; compass|call_avail|sdu|ui_upd) echo 39 ;; car) echo 41 ;; link) echo 42 ;; logbuf|cpu) echo 45 ;; jitter) echo 47 ;; tlat) echo 60 ;; vkeep) echo 61 ;; dr|sysaudio) echo 63 ;; plat) echo 64 ;; pace) echo 50 ;; vim) echo 54 ;; par) echo 55 ;; guidduck) echo 56 ;;
    *) echo 0 ;;
    esac
}
# Hinweis, wenn die gewaehlte Variante den Schluessel noch nicht kennt
key_note() {
    km=$(key_min $1); cv=$(card_variant); cn=$(vnum $cv)
    [ "$cn" -ge "$km" ] 2>/dev/null || say "HINWEIS: $1 wirkt erst ab RC$km (gewaehlt: $cv)."
}

# Abhaengigkeiten nach einem Variantenwechsel nachziehen
fix_deps() {
    cn=$(vnum $(card_variant))
    # RC21-NavRoute braucht navtrace=1, sonst kein Navi-Kanal (Kanal 9)
    if [ "$cn" -ge 21 ]; then
        case "$(cfg_get navtrace)" in 1|2) ;; *) cfg_edit navtrace 1 set && say "Abhaengigkeit: navtrace=1 gesetzt (RC21+ braucht den Navi-Trace)" ;; esac
    fi
    # AA-Protokoll 1.6/1.7 stuerzt bei Navi/Mikrofon ab, ausser mit RC21+
    if [ "$cn" -lt 21 ] && { [ -f $XSW/AA_PROTO ] || [ -f $RUN/proto ]; }; then
        do_proto off >/dev/null && say "Abhaengigkeit: AA-Protokoll auf OEM 1.3 zurueck (1.6/1.7 nur mit RC21+ stabil)"
    fi
    # copy=4 (Zero-Copy) gibt es erst ab RC19, aeltere Varianten fallen auf copy=3
    if [ "$cn" -lt 19 ]; then
        case "$(cfg_get copy)" in 4) cfg_edit copy 3 set && say "Abhaengigkeit: copy=4 gibt es erst ab RC19, auf copy=3 gesetzt" ;; esac
    fi
}

# Variante, die gerade im RAM liegt bzw. laeuft
ram_variant() {
    if [ -f $RUN/AndroidAuto.variant ]; then cat $RUN/AndroidAuto.variant
    elif [ -f $MD/running ]; then cat $MD/running
    else echo "?"; fi
}

# Schalter auf der Karte: genau AA_RCn aktiv (andere -> .off), ENABLE_AA an
card_select() {
    V=$1
    nr=${V#RC}; nr=${nr%%[!0-9]*}
    for sw in $XSW/AA_RC*; do
        [ -f "$sw" ] || continue
        n=${sw##*/AA_RC}
        case "$n" in ""|*[!0-9]*) continue ;; esac
        [ "$n" = "$nr" ] && continue
        mv -f "$sw" "$sw.off"
    done
    case "$V" in
    RC7-Pipeline) ;;                                     # Standard ohne Schalter
    *) if [ -f $XSW/AA_RC$nr.off ]; then mv -f $XSW/AA_RC$nr.off $XSW/AA_RC$nr; else : > $XSW/AA_RC$nr; fi ;;
    esac
    if [ ! -f $XSW/ENABLE_AA ]; then
        if [ -f $XSW/ENABLE_AA.off ]; then mv -f $XSW/ENABLE_AA.off $XSW/ENABLE_AA; else : > $XSW/ENABLE_AA; fi
    fi
    sync 2>/dev/null
}

do_variant() {
    need_card
    V=$1
    if [ "$V" = OEM ]; then
        [ -f $XSW/ENABLE_AA ] && mv -f $XSW/ENABLE_AA $XSW/ENABLE_AA.off
        sync 2>/dev/null
        if starter_on; then
            # Starter findet keine RAM-Kopie und kein ENABLE_AA -> startet AndroidAuto.oem
            rm -f $RUN/AndroidAuto $RUN/AndroidAuto.variant
        elif [ -e $PROCBOOT/AndroidAuto ]; then
            # ohne Starter zeigt der Link auf die RAM-Kopie: OEM-Original hineinlegen
            S=$XBIN/aa/AndroidAuto.OEM
            [ "$(fsize $S)" = $OEMSIZE ] || { say "FEHLER: mods/bin/aa/AndroidAuto.OEM fehlt oder falsche Groesse"; return 1; }
            cp $S $RUN/AndroidAuto.part && chmod 755 $RUN/AndroidAuto.part && mv -f $RUN/AndroidAuto.part $RUN/AndroidAuto || { say "FEHLER beim Kopieren"; return 1; }
        fi
        echo OEM > $MD/running
        [ -f $XSW/AA_PROTO ] && do_proto off >/dev/null
        say "Variante: OEM (Original). Karte: ENABLE_AA aus."
        return 0
    fi
    case "$V" in RC[0-9]*-*) ;; *) say "FEHLER: unbekannte Variante $V"; return 1 ;; esac
    S=$XBIN/aa/AndroidAuto.$V
    W=$(fsize $S)
    [ "$W" -ge $AA_MIN ] 2>/dev/null || { say "FEHLER: $V fehlt auf der Karte oder ist zu klein"; return 1; }
    card_select $V
    C=$(card_variant)
    [ "$C" = "$V" ] || say "WARNUNG: der Starter wuerde $C nehmen (mehrere Dateien mit derselben Nummer?)"
    mkdir -p $RUN 2>/dev/null
    if ! { cp $S $RUN/AndroidAuto.part && chmod 755 $RUN/AndroidAuto.part && [ "$(fsize $RUN/AndroidAuto.part)" = "$W" ] && mv -f $RUN/AndroidAuto.part $RUN/AndroidAuto; }; then
        rm -f $RUN/AndroidAuto.part
        say "FEHLER beim Kopieren nach $RUN"; return 1
    fi
    if starter_on; then
        echo $V > $RUN/AndroidAuto.variant
    elif [ ! -e $PROCBOOT/AndroidAuto ]; then
        ln -sP $RUN/AndroidAuto $PROCBOOT/AndroidAuto && say "Link $PROCBOOT/AndroidAuto gesetzt"
    fi
    echo $V > $MD/running
    cfg_ram
    say "Variante: $V gewaehlt (Karte und RAM)."
    fix_deps
}

# ---------- Einstellungen ----------
allowed() {
    case "$1=$2" in
    dpi=1[0-9][0-9]|dpi=[6-9][0-9]|dpi=[2-4][0-9][0-9]) return 0 ;;
    credits=[1-8]) return 0 ;;
    fps=30|fps=60) return 0 ;;
    copy=[0-4]) return 0 ;;                       # 4 = Zero-Copy (ab RC19)
    vsync=[01]|buffers=[23]) return 0 ;;
    prio=1[0-9]|prio=2[0-9]|prio=30) return 0 ;;
    rxprio=[1-3][0-9]|rxprio=40) return 0 ;;
    afocus=[0-3]) return 0 ;;
    gps=[01]) return 0 ;;                         # GPS-Logger (ab RC28)
    bt=[01]) return 0 ;;                          # BT-/Kanal-Logger (ab RC29)
    touch=[012]|ui=[01]|guid48=[01]|bye=[01]|radio=[01234]|cmedia=[01]|huui=[012]|trace=[01]|vr_media=[01]|phone_gps=[012]|nav_back=[012]|compass=[01]|call_avail=[01]|sdu=[01]|ui_upd=[01]|car=[01]|link=[01]|logbuf=[01]|cpu=[012]|jitter=[01]|tlat=[01]|plat=[01]|vkeep=[0-9]|vkeep=[1-9][0-9]|vkeep=[1-9][0-9][0-9]|vkeep=[12][0-9][0-9][0-9]|vkeep=3[0-5][0-9][0-9]|vkeep=3600|pace=0|pace=[2-9][0-9]|pace=1[0-4][0-9]|pace=150|vim=[0123]|dr=[012]|sysaudio=[01]|guidduck=[01]|par=[5-9][0-9][0-9][0-9]|par=1[0-9][0-9][0-9][0-9]|par=20000|gps_rate=[0-9]|gps_rate=10|gps_lead=0|gps_lead=[1-9][0-9][0-9]|gps_lead=1[0-9][0-9][0-9]|gps_lead=2000|fuel=[0-9]|fuel=1[0-2]|ping_to=0|ping_to=[1-9][0-9][0-9][0-9]|ping_to=[12][0-9][0-9][0-9][0-9]|ping_to=30000|ui_theme=[012]|ui_hide=[0-7]|myou=[023]) return 0 ;;   # AA 6.x (ab RC31)
    touch_to=[3-9][0-9][0-9]|touch_to=[1-9][0-9][0-9][0-9]|touch_to=10000) return 0 ;;
    ui_[ltrb]=[0-9]|ui_[ltrb]=[1-9][0-9]|ui_[ltrb]=1[0-9][0-9]|ui_[ltrb]=2[0-3][0-9]|ui_[ltrb]=240) return 0 ;;
    profile=[01]|phonetrace=[01]|media=[01]|navtrace=[012]) return 0 ;;
    esac
    return 1
}

do_set() {
    allowed "$1" "$2" || { say "FEHLER: $1=$2 ist nicht erlaubt"; return 1; }
    if [ "$1" = navtrace ] && [ "$2" = 0 ]; then
        [ "$(vnum $(card_variant))" -ge 21 ] && say "HINWEIS: RC21+ braucht navtrace=1 fuer den Navi-Kanal."
        hmi_on && say "HINWEIS: die HMI-Erweiterung (Pfeile im Kombi) braucht navtrace=1."
    fi
    if [ "$1" = media ] && [ "$2" = 0 ] && hmi_on; then say "HINWEIS: der AA-Titel im Kombi (HMI-Erweiterung) braucht media=1."; fi
    cfg_edit "$1" "$2" set && say "aa.cfg: $1=$2"
    key_note $1
    case "$1" in touch|touch_to|ui|ui_?|ui_theme|ui_hide|myou|guid48|bye|radio|cmedia|huui|trace|vr_media|ping_to|fuel)
        case "$(cat $RUN/proto 2>/dev/null)" in 6.2|1.7) ;; *) say "HINWEIS: $1 wirkt nur mit Protokoll 6.2 oder 1.7 (Seite Protokoll), das Handy schaltet nach Version frei." ;; esac ;;
    esac
    case "$1=$2" in afocus=[23])
        [ "$(vnum $(card_variant))" -ge 27 ] || say "HINWEIS: afocus=$2 wirkt erst ab RC27 (gewaehlt: $(card_variant)), RC26 nutzt nur Wert 1." ;;
    esac
}

do_unset() {
    case "$1" in dpi|credits|fps|copy|vsync|buffers|prio|rxprio|afocus|gps|bt|touch|touch_to|ui|ui_l|ui_t|ui_r|ui_b|ui_theme|ui_hide|myou|guid48|bye|radio|cmedia|huui|trace|vr_media|ping_to|fuel|gps_lead|gps_rate|phone_gps|nav_back|compass|call_avail|sdu|ui_upd|car|link|logbuf|cpu|jitter|tlat|plat|vkeep|pace|vim|par|guidduck|profile|navtrace|phonetrace|media) ;;
    *) say "FEHLER: $1 nicht erlaubt"; return 1 ;; esac
    cfg_edit "$1" "" unset && say "aa.cfg: $1 auskommentiert (eingebauter Standard)"
}

do_ident() {
    case "$1" in
    google)
        cfg_edit make Google set && cfg_edit model "Desktop Head Unit" set &&
        cfg_edit hu_make Google set && cfg_edit hu_model "Desktop Head Unit" set &&
        say "Kennung: Google Desktop Head Unit (private Apps moeglich)" ;;
    vw)
        for k in make model hu_make hu_model; do cfg_edit $k "" unset || return 1; done
        say "Kennung: Radio (Volkswagen / Delphi)" ;;
    *) say "FEHLER: ident google|vw"; return 1 ;;
    esac
}

do_proto() {
    need_card
    case "$1" in
    off)
        [ -f $XSW/AA_PROTO ] && mv -f $XSW/AA_PROTO $XSW/AA_PROTO.off
        rm -f $RUN/lib/libautoreceiver.so.1 $RUN/proto
        say "AA-Protokoll: OEM (1.3)" ;;
    62)
        PV=6.2
        L=$XBIN/aa/lib/libautoreceiver.so.1.v$1
        [ "$(fsize $L)" = $LIBSIZE ] || { say "FEHLER: mods/bin/aa/lib/libautoreceiver.so.1.v$1 fehlt oder falsche Groesse"; return 1; }
        cv=$(card_variant)
        if [ "$(vnum $cv)" -lt 21 ]; then
            say "NICHT GESETZT: unter $PV stuerzt AA bei Navi/Mikrofon ab, ausser mit RC21 oder neuer."
            say "Erst unter 'AA Variante' RC21+ waehlen (gewaehlt: $cv)."
            return 1
        fi
            grep -q "STARTER_VERSION=8" $BIN/AndroidAuto 2>/dev/null && grep -q "62\*|6.2\*" $BIN/AndroidAuto 2>/dev/null || say "WARNUNG: Starter v8 (mit 6.1/6.2) nicht installiert. Ein aelterer Starter laedt beim naechsten Start 1.6/1.7 statt $PV (Schalter INSTALL_STARTER aktualisiert ihn)."
        echo $1 > $XSW/AA_PROTO; rm -f $XSW/AA_PROTO.off; sync 2>/dev/null
        mkdir -p $RUN/lib && cp $L $RUN/lib/libautoreceiver.so.1.part && mv -f $RUN/lib/libautoreceiver.so.1.part $RUN/lib/libautoreceiver.so.1 && echo "$PV" > $RUN/proto
        say "AA-Protokoll: $PV"
        say "HINWEIS: $PV ist eine Testoption (Standard bleibt aus). Wirkt nach Neustart von Android Auto."
        return 0 ;;
    *) say "FEHLER: proto off|62"; return 1 ;;
    esac
}

do_kbd() {  # RC55 keyboard preset
    case "$1" in
    on)  do_set dpi 130 && do_set par 11800 || return 1; say "Tastatur breit: dpi 130, par 11800 (wirkt ab RC55 nach Neustart)." ;;
    off) do_set dpi 110 || return 1; do_unset par 2>/dev/null; say "Tastatur wie bisher: dpi 110, par aus." ;;
    *) say "FEHLER: kbd on|off"; return 1 ;;
    esac
}

do_defaults() {
    for kv in dpi=110 credits=4 fps=60 copy=3 vsync=0 buffers=3 prio=21; do
        do_set ${kv%%=*} ${kv#*=} || return 1
    done
    say "Stabile Werte gesetzt (RC17, am Radio bestaetigt)."
}

# ---------- Schalter in mods/ ----------
hmi_on() { [ -f /extbin/apps/hmi/HMI/config/oem/bundles.properties ] || grep -q "AAHmiExt" /extbin/apps/hmi/HMI/config/bundles.properties 2>/dev/null; }
sw_on() { [ -f $XSW/$1 ]; }
sw_set() {  # sw_set <NAME> on|off ; aus = umbenennen nach .off (Inhalt bleibt)
    if [ "$2" = on ]; then
        [ -f $XSW/$1 ] && return 0
        if [ -f $XSW/$1.off ]; then mv -f $XSW/$1.off $XSW/$1; else : > $XSW/$1; fi
    else
        [ -f $XSW/$1 ] && mv -f $XSW/$1 $XSW/$1.off
    fi
    sync 2>/dev/null
}
# alte Ergebnis-Markierungen (.done/.failed) eines Einmal-Schalters wegraeumen
sw_clean() { for x in done failed skipped; do [ -f "$XSW/$1.$x" ] && mv -f "$XSW/$1.$x" "$XSW/$1.$x.old"; done; }

do_switch() {
    need_card
    S=$1; W=$2
    case "$W" in on|off) ;; *) say "FEHLER: switch <NAME> on|off"; return 1 ;; esac
    case "$S" in
    DUMPER)
        [ "$W" = on ] && [ ! -x /extbin/apps/usr/bin/dumper ] && { say "FEHLER: /extbin/apps/usr/bin/dumper fehlt"; return 1; }
        sw_set DUMPER $W
        say "Core-Dumps (DUMPER): $W. Wirkt ab dem naechsten Radiostart (Dumps nach mods/log)." ;;
    ENABLE_SSH)
        [ "$W" = on ] && [ ! -f $M/bin/ssh/start-ssh.sh ] && { say "FEHLER: ssh/start-ssh.sh fehlt auf der Karte"; return 1; }
        sw_set ENABLE_SSH $W
        say "SSH (Dropbear): $W. Wirkt ab dem naechsten Radiostart." ;;
    AUTO_REBOOT)
        sw_set AUTO_REBOOT $W
        say "Automatischer Neustart nach HMI-Installation: $W." ;;
    WATCH)
        sw_set WATCH $W
        say "AA-Waechter (WATCH): $W. Wirkt ab dem naechsten Radiostart (mods/log/watch.log)." ;;
    DIAG)
        [ -f $XBIN/diaglog/diag.sh ] || { say "FEHLER: mods/bin/diaglog fehlt auf der Karte"; return 1; }
        sw_set DIAG $W
        say "Diagnose-Logger (DIAG): $W. Wirkt ab dem naechsten Radiostart (mods/log, sysinfo.log); aus = beendet sich innerhalb 5 s." ;;
    BT_PERSIST)
        [ -f $XBIN/btpers/btpers.sh ] || { say "FEHLER: mods/bin/btpers fehlt auf der Karte"; return 1; }
        sw_set BT_PERSIST $W
        say "Bluetooth-Kopplung sichern (BT_PERSIST): $W. Wirkt ab dem naechsten Radiostart (mods/log/btpers.log)." ;;
    HIDE_STATUS)
        sw_set HIDE_STATUS $W
        say "OEM-Statusbilder ausblenden: $W. Wirkt ab dem naechsten Radiostart." ;;
    AA_NO_RESTART|AA_FORCE_RESTART)
        sw_set $S $W
        if [ "$W" = on ]; then
            O=AA_FORCE_RESTART; [ $S = AA_FORCE_RESTART ] && O=AA_NO_RESTART
            sw_on $O && { sw_set $O off; say "Abhaengigkeit: $O ausgeschaltet (schliesst sich mit $S aus)"; }
        fi
        say "$S: $W. Gilt fuer boot.sh beim naechsten Radiostart." ;;
    INSTALL_HMI_EXT|UNINSTALL_HMI_EXT)
        [ -f $XBIN/hmi-ext/install-hmi-ext.sh ] || { say "FEHLER: mods/bin/hmi-ext fehlt auf der Karte"; return 1; }
        sw_set $S $W
        if [ "$W" = on ]; then
            O=UNINSTALL_HMI_EXT; [ $S = UNINSTALL_HMI_EXT ] && O=INSTALL_HMI_EXT
            sw_on $O && { sw_set $O off; say "Abhaengigkeit: $O ausgeschaltet"; }
            sw_clean $S
        fi
        if [ "$S" = INSTALL_HMI_EXT ] && [ "$W" = on ]; then
            cn=$(vnum $(card_variant))
            case "$(cfg_get navtrace)" in 1|2) ;; *) cfg_edit navtrace 1 set && say "Abhaengigkeit: navtrace=1 gesetzt (Pfeile im Kombi)" ;; esac
            if [ "$cn" -ge 20 ]; then
                [ "$(cfg_get media)" = 1 ] || { cfg_edit media 1 set && say "Abhaengigkeit: media=1 gesetzt (AA-Titel im Kombi)"; }
            else
                say "HINWEIS: der AA-Titel im Kombi braucht RC20+ (gewaehlt: $(card_variant))."
            fi
            say "HMI-Erweiterung wird beim naechsten Radiostart installiert, danach ist noch ein Neustart noetig."
        elif [ "$W" = on ]; then
            say "HMI-Erweiterung wird beim naechsten Radiostart entfernt, danach ist noch ein Neustart noetig."
        else
            say "$S: aus."
        fi ;;
    INSTALL_STARTER)
        [ -f $XBIN/starter/install-starter.sh ] || { say "FEHLER: mods/bin/starter fehlt"; return 1; }
        sw_set INSTALL_STARTER $W; [ "$W" = on ] && sw_clean INSTALL_STARTER
        say "Starter-Installation/-Update: $W. Laeuft beim naechsten Radiostart (mit Hinweisbild)." ;;
    WLAN_DIREKT)
        [ -f $XBIN/wlan/wlan.sh ] || { say "FEHLER: mods/bin/wlan fehlt auf der Karte"; return 1; }
        sw_set WLAN_DIREKT $W
        say "WLAN-Direktverbindung zur App (WLAN_DIREKT): $W. Wirkt ab dem naechsten Radiostart (mods/log/wlan.log)." ;;
    WLAN_AUTO)
        sw_set WLAN_AUTO $W
        say "WLAN automatisch mit dem App-Hotspot verbinden (WLAN_AUTO): $W. Wirkt nach spaetestens 10 s (HMI-Komponente aawlan, mods/log/wlanap.log)." ;;
    GST_PROBE)
        [ -f $XBIN/gst/gst.sh ] || { say "FEHLER: mods/bin/gst fehlt auf der Karte"; return 1; }
        sw_set GST_PROBE $W
        say "GStreamer-Probe (GST_PROBE): $W. Wirkt ab dem naechsten Radiostart (Messung 240 s nach dem Start, mods/log/gst.log)." ;;
    MCP_FAST)
        [ -f $XBIN/mcp/mcp.sh ] || { say "FEHLER: mods/bin/mcp fehlt auf der Karte"; return 1; }
        sw_set MCP_FAST $W
        say "Decoder schnell (MCP_FAST, mcpfast): $W. Wirkt ab dem naechsten Radiostart (aus = OEM-Decoderfirmware, mods/log/mcp.log)." ;;
    MCP_LOG)
        [ -f $XBIN/mcp/mcp.sh ] || { say "FEHLER: mods/bin/mcp fehlt auf der Karte"; return 1; }
        sw_set MCP_LOG $W
        say "Decoder-Log (MCP_LOG, MCPUtility -log -get): $W. Wirkt ab dem naechsten Radiostart (mods/log/mcplog.log)." ;;
    *) say "FEHLER: Schalter $S nicht im Menue"; return 1 ;;
    esac
}

# Name des GPS-Logs (aa.cfg gps_log=, nur Dateiname in mods/log, sonst gps.log)
# Name eines Logs aus aa.cfg <schluessel>_log= (nur Dateiname in mods/log), sonst Standard
logname() {  # logname <schluessel> <standard>
    n=$(cfg_get ${1}_log); n=${n##*/}
    case "$n" in ""|.*) n=$2 ;; esac
    echo "$n"
}
gps_logname() {
    n=$(cfg_get gps_log); n=${n##*/}
    case "$n" in ""|.*) n=gps.log ;; esac
    echo "$n"
}

do_log() {
    need_card
    case "$1" in
    crash) F=$M/log/crash.log ;;
    boot)  F=$M/log/boot.log ;;
    menu)  F=$M/log/menu.log ;;
    car)   F=$M/log/aacar.log ;;
    keys)  F=$M/log/aakeys.log ;;
    touch) F=$M/log/aatouch.log ;;
    tlat)  F=$M/log/tlat.log ;;
    plat)  F=$M/log/plat.log ;;
    cp)    F=$M/log/cp-profile.log ;;
    cpstart) F=$M/log/cp-starter.log ;;
    app)   F=$RUN/aaapp/aaappd.log ;;
    wlan)  F=$M/log/wlan.log ;;
    hmi)   F=$M/log/hmi-ext.log ;;
    backup) F=$M/log/backup.log ;;
    chipid) F=$M/log/chipid.log ;;
    gps)   F=$M/log/$(gps_logname) ;;
    bt)    F=$M/log/bt.log ;;
    aa6)   F=$M/log/$(logname aa6 aa6.log) ;;
    aalink) F=$M/log/$(logname link aalink.log) ;;
    radio) F=$M/log/radio.log ;;
    cmedia) F=$M/log/cmedia.log ;;
    btpers) F=$M/log/btpers.log ;;
    btaudio) F=$M/log/btaudio.log ;;
    mcp)   F=$M/log/mcp.log ;;
    mcplog) F=$M/log/mcplog.log ;;
    *) echo "FEHLER: log crash|boot|menu|car|keys|cp|cpstart|app|hmi|backup|gps|bt|aa6|aalink|radio|cmedia|btpers|btaudio|mcp|mcplog"; return 1 ;;
    esac
    [ -f "$F" ] || { echo "$F gibt es (noch) nicht."; return 0; }
    echo "== $F ($(fsize $F) Bytes), letzte 60 Zeilen:"
    awk '{ a[NR%60]=$0 } END { s=NR-59; if (s<1) s=1; for (i=s; i<=NR; i++) print a[i%60] }' "$F"
    if [ "$1" = crash ]; then ls $M/log/*.core 2>/dev/null | awk 'NR==1{print "Core-Dumps in mods/log:"} {print "   " $0}'; fi
    return 0
}

# GEM-Eintrag fuer einen Ein/Aus-Schalter
tog() {  # tog <NAME> <text>
    if [ -n "$CAT" ]; then
        [ -n "$C_SKIP" ] && return 0
        cat_flush
        if sw_on $1; then c=an; else c=aus; fi
        echo "i|$(cclean "$2")|$c|an=switch $1 on;aus=switch $1 off"
        return 0
    fi
    if sw_on $1; then item "$2: AN   (waehlen = aus)" "switch $1 off"
    else item "$2: aus   (waehlen = an)" "switch $1 on"; fi
}

# ---------- Netzwerk / SSH ----------
SSHRUN=/ramdisk/mib2ssh
WSTACK=/dev/d_ugzzf
wlan_ip() { SOCK=$WSTACK ifconfig -a 2>/dev/null | awk '/^[^ \t]/{i=$1; sub(":$","",i)} /inet /{ if (i=="wlan0") { print $2; exit } }'; }
ssh_up() { [ -f $SSHRUN/dropbear-$1.pid ] && kill -0 $(cat $SSHRUN/dropbear-$1.pid) 2>/dev/null; }

do_net() {
    W=$(SOCK=$WSTACK ifconfig -a 2>&1)
    E=$( (unset SOCK; ifconfig -a) 2>&1)
    WIP=$(echo "$W" | awk '/^[^ \t]/{i=$1; sub(":$","",i)} /inet /{ if (i=="wlan0") { print $2; exit } }')
    WMAC=$(echo "$W" | awk '/^wlan0/{f=1} f && /address:/{print $2; exit}')
    if [ -n "$WIP" ]; then echo "WLAN wlan0:   $WIP"; else echo "WLAN wlan0:   keine IPv4-Adresse (nicht verbunden / Hotspot aus)"; fi
    [ -n "$WMAC" ] && echo "MAC wlan0:    $WMAC"
    echo "$W" | awk '/^[^ \t]/{i=$1; sub(":$","",i)} /inet /{ if (i!="wlan0" && i !~ /^lo/) print "WLAN/BT:      " i " " $2 }'
    echo "$E" | awk '/^[^ \t]/{i=$1; sub(":$","",i)} /inet /{ if (i !~ /^(lo|ppp)/) print "USB-Ethernet: " i " " $2 }'
    for n in wlan eth; do
        if ssh_up $n; then echo "SSH $n:      laeuft (PID $(cat $SSHRUN/dropbear-$n.pid))"; else echo "SSH $n:      aus"; fi
    done
    [ -n "$WIP" ] && ssh_up wlan && echo ">> ssh root@$WIP   (Login root / secret)"
    [ -f $XSW/ENABLE_SSH ] && echo "SSH-Autostart beim Radiostart: an" || echo "SSH-Autostart beim Radiostart: aus"
    return 0
}

do_ssh() {
    need_card
    [ -f $M/bin/ssh/start-ssh.sh ] || { say "FEHLER: ssh/ auf der Karte fehlt"; return 1; }
    case "$1" in
    start)
        say "SSH wird gestartet ..."
        MIB2SSH_RUN=$SSHRUN ksh $M/bin/ssh/start-ssh.sh 2>&1
        ssh_up wlan && say "SSH laeuft." || say "FEHLER: SSH ueber WLAN laeuft nicht (Ausgabe oben)."
        echo; do_net ;;
    stop)
        MIB2SSH_RUN=$SSHRUN ksh $M/bin/ssh/stop-ssh.sh 2>&1
        say "SSH gestoppt (offene Sitzungen laufen bis zum Abmelden weiter)." ;;
    *) say "FEHLER: ssh start|stop"; return 1 ;;
    esac
}

# ---------- Kombi-Pfeile (HMI-Erweiterung, mods/config/aanav.cfg) ----------
NAVCFG_REL=config/aanav.cfg
nav_get() { O=$CFG; CFG=$M/$NAVCFG_REL; cfg_get "$1"; CFG=$O; }
do_nav() {
    need_card
    case "$1=$2" in test=[012]|dir_cw=[01]|dest=[01]|force_rg=[01]|bargraph=[01]|leave=[01]|resend=[01]|predict=[01]|rb_guess=[01]) ;; *) say "FEHLER: nav test 0|1|2, nav dir_cw|dest|force_rg|bargraph|leave|resend|predict|rb_guess 0|1"; return 1 ;; esac
    [ -f $M/$NAVCFG_REL ] || { say "FEHLER: mods/config/aanav.cfg fehlt auf der Karte (kommt mit der HMI-Erweiterung)"; return 1; }
    O=$CFG; CFG=$M/$NAVCFG_REL; NORAM=1
    cfg_edit "$1" "$2" set; r=$?
    CFG=$O; NORAM=""
    [ $r = 0 ] || return 1
    case "$1=$2" in
    test=0) say "Kombi-Pfeile: Normalbetrieb." ;;
    test=1) say "Kombi-Pfeiltest: Pfeil dreht sich alle 4 s um 45 Grad (Text 'Test dir=...')." ;;
    test=2) say "Kombi-Symboltest: alle Symbole nacheinander (Text 'Test main=...')." ;;
    dir_cw=0) say "Pfeilrichtung: gespiegelt (gegen den Uhrzeigersinn)." ;;
    dir_cw=1) say "Pfeilrichtung: normal (im Uhrzeigersinn)." ;;
    dest=1) say "Kombi: Entfernung und Restzeit zum Ziel an (nur mit AA-Protokoll 1.7)." ;;
    dest=0) say "Kombi: Entfernung und Restzeit zum Ziel aus." ;;
    force_rg=1) say "Kombi: Zielfuehrung wird als aktiv gemeldet (Pfeile statt Kompass ohne Navi-Kartendaten)." ;;
    force_rg=0) say "Kombi: VW-Zustand unveraendert (ohne Navi-Kartendaten nur Kompass)." ;;
    bargraph=1) say "Kombi: Annaeherungsbalken an." ;;
    bargraph=0) say "Kombi: Annaeherungsbalken aus." ;;
    leave=1) say "Kombi: nach dem Ende der Zielfuehrung meldet das Radio 2 s Navi aus, damit das Kombi die Navi-Seite verlaesst (Test)." ;;
    leave=0) say "Kombi: Navi-Seite bleibt nach der Zielfuehrung stehen." ;;
    resend=1) say "Kombi: Pfeil, Entfernung und Zielfuehrungszustand werden alle 3 s erneut gesendet." ;;
    resend=0) say "Kombi: Pfeil wird nur bei einer Aenderung gesendet." ;;
    predict=1) say "Kombi: Entfernung wird zwischen den AA-Meldungen mit dem GPS-Tempo heruntergezaehlt." ;;
    predict=0) say "Kombi: Entfernung nur so, wie AA sie meldet." ;;
    rb_guess=0) say "Kombi: Kreisverkehr ohne Winkel zeigt das neutrale Kreisverkehr-Symbol und die Ausfahrtnummer vor dem Strassennamen." ;;
    rb_guess=1) say "Kombi: Kreisverkehr ohne Winkel: Richtung wird aus der Ausfahrtnummer geraten (1 rechts, 2 geradeaus, 3 links)." ;;
    esac
    say "Wirkt nach hoechstens 10 s, kein Neustart noetig."
    [ "$1" = test ] && [ "$2" != 0 ] && say "Der Test laeuft nur, wenn die VW-Navigation keine Route fuehrt."
    hmi_on || say "HINWEIS: die HMI-Erweiterung ist noch nicht installiert (Seite AA Schalter)."
    case "$(cfg_get navtrace)" in 1|2) ;; *) say "HINWEIS: navtrace=1 fehlt in aa.cfg (Pfeile brauchen den Navi-Trace)." ;; esac
    return 0
}

# ---------- Fahrzeugwerte in der MFA (HMI-Erweiterung, mods/config/aacar.cfg) ----------
CARCFG_REL=config/aacar.cfg
car_get() { O=$CFG; CFG=$M/$CARCFG_REL; cfg_get "$1"; CFG=$O; }
do_car() {
    need_card
    case "$1=$2" in show=[012]|test=[012]|log=[01]|phone=[01]|rvc=[01]) ;; *) say "FEHLER: car show 0|1|2, car test 0|1|2, car log 0|1, car phone 0|1 oder car rvc 0|1"; return 1 ;; esac
    [ -f $M/$CARCFG_REL ] || { say "FEHLER: mods/config/aacar.cfg fehlt auf der Karte (kommt mit der HMI-Erweiterung)"; return 1; }
    O=$CFG; CFG=$M/$CARCFG_REL; NORAM=1
    cfg_edit "$1" "$2" set; r=$?
    CFG=$O; NORAM=""
    [ $r = 0 ] || return 1
    case "$1=$2" in
    show=0) say "Fahrzeugwerte: MFA zeigt wieder den normalen Audiotext (Logger laeuft weiter, wenn an)." ;;
    show=1) say "Fahrzeugwerte: MFA-Audioseite zeigt jetzt immer die Werte (Seiten in mods/config/aacar.cfg)." ;;
    show=2) say "Fahrzeugwerte: MFA wechselt zwischen Werten und normalem Audiotext." ;;
    test=0) say "MFA-Testbild aus." ;;
    test=1) say "MFA-Testbild Lineal: zaehle die sichtbaren Zeichen und Zeilen auf der Audioseite." ;;
    test=2) say "MFA-Testbild Zeichentest: Umlaute und Gradzeichen." ;;
    log=0) say "Fahrzeugwerte-Logger aus." ;;
    log=1) say "Fahrzeugwerte-Logger an: mods/log/aacar.log (Seite AA Logs)." ;;
    phone=0) say "Telefonmenue im Kombi zeigt wieder die normalen Favoriten." ;;
    phone=1) say "Telefonmenue im Kombi zeigt die Werteliste (list1..list6 in mods/config/aacar.cfg). Auswahl ruft nie an; bei Anruf echte Anzeige." ;;
    rvc=1) say "Lenkwinkel fuer die Rueckfahrlinien: alle 40 ms nach /ramdisk/sdmods/rvc (nur RAM)." ;;
    rvc=0) say "Lenkwinkel fuer die Rueckfahrlinien aus (rvcdyn nimmt dann aa_car, 1 x pro Sekunde)." ;;
    esac
    say "Wirkt nach hoechstens 10 s, kein Neustart noetig."
    hmi_on || say "HINWEIS: die HMI-Erweiterung ist noch nicht installiert (Seite AA Schalter)."
    return 0
}

# ---------- Tasten umbelegen (HMI-Erweiterung, mods/config/aakeys.cfg) ----------
KEYCFG_REL=config/aakeys.cfg
keys_get() { O=$CFG; CFG=$M/$KEYCFG_REL; cfg_get "$1"; CFG=$O; }
do_keys() {
    need_card
    case "$1=$2" in
    comp=on)  rm -f $XSW/HMI_OFF_aakeys.Component; sync 2>/dev/null; log "aakeys an"
              say "aakeys an (wirkt nach dem naechsten Radiostart)."; return 0 ;;
    comp=off) : > $XSW/HMI_OFF_aakeys.Component; sync 2>/dev/null; log "aakeys aus"
              say "aakeys komplett aus (wirkt nach dem naechsten Radiostart). Alle Tasten wie von VW."; return 0 ;;
    remap=[01]|log=[01]|long=[01]) ;;
    rule=*) keys_rule "$2" "$3"; return $? ;;
    *) say "FEHLER: keys remap 0|1, keys log 0|1, keys long 0|1, keys rule <T:K> on|off oder keys comp on|off"; return 1 ;;
    esac
    [ -f $M/$KEYCFG_REL ] || { say "FEHLER: mods/config/aakeys.cfg fehlt auf der Karte (kommt mit der HMI-Erweiterung)"; return 1; }
    O=$CFG; CFG=$M/$KEYCFG_REL; NORAM=1
    cfg_edit "$1" "$2" set; r=$?
    CFG=$O; NORAM=""
    [ $r = 0 ] || return 1
    case "$1=$2" in
    remap=0) say "Tasten-Umbelegung aus: alle Tasten wie von VW (Logger laeuft weiter, wenn an)." ;;
    remap=1) say "Tasten-Umbelegung an (Regeln in mods/config/aakeys.cfg, nur wenn Android Auto verbunden)." ;;
    log=0) say "Tasten-Logger aus." ;;
    log=1) say "Tasten-Logger an: mods/log/aakeys.log (Seite AA Tasten)." ;;
    long=1) say "Langer Druck = Original-VW-Funktion, kurzer Druck = Umbelegung (wirkt beim Loslassen)." ;;
    long=0) say "Langer Druck aus: umbelegte Tasten wirken sofort beim Druecken, nie VW." ;;
    esac
    say "Wirkt nach hoechstens 10 s, kein Neustart noetig."
    hmi_on || say "HINWEIS: die HMI-Erweiterung ist noch nicht installiert (Seite AA Schalter)."
    return 0
}

# ---------- Touch-Latenz + ABT-Einstellungen (HMI-Erweiterung aatouch, mods/config/aatouch.cfg) ----------
TOUCHCFG_REL=config/aatouch.cfg
touch_get() { O=$CFG; CFG=$M/$TOUCHCFG_REL; cfg_get "$1"; CFG=$O; }
do_touch() {
    need_card
    case "$1=$2" in
    comp=on)  rm -f $XSW/HMI_OFF_aatouch.Component; sync 2>/dev/null; log "aatouch an"
              say "aatouch an (wirkt nach dem naechsten Radiostart)."; return 0 ;;
    comp=off) : > $XSW/HMI_OFF_aatouch.Component; sync 2>/dev/null; log "aatouch aus"
              say "aatouch komplett aus (wirkt nach dem naechsten Radiostart). ABT-Werte bleiben wie von VW."; return 0 ;;
    summary=*) [ -f $M/log/aatouch.log ] || { say "Noch kein mods/log/aatouch.log (AA verbinden, tippen, 10 s warten)."; return 0; }
              awk '/^A |^W |^R |^F |^cfg/ { a[++n] = $0 } /^S / { s[++m] = $0 } END { for (i = (n > 20 ? n - 19 : 1); i <= n; i++) print a[i]; for (i = (m > 12 ? m - 11 : 1); i <= m; i++) print s[i] }' < $M/log/aatouch.log
              return 0 ;;
    log=[01]|abt=[01]|beep=[01]|drag_pct=100|drag_pct=50|drag_pct=25|mclick_pct=100|mclick_pct=50|mclick_pct=25) ;;
    *) say "FEHLER: touch log 0|1, touch abt 0|1, touch beep 0|1, touch drag_pct 100|50|25, touch mclick_pct 100|50|25, touch summary, touch comp on|off"; return 1 ;;
    esac
    [ -f $M/$TOUCHCFG_REL ] || { say "FEHLER: mods/config/aatouch.cfg fehlt auf der Karte (kommt mit der HMI-Erweiterung)"; return 1; }
    O=$CFG; CFG=$M/$TOUCHCFG_REL; NORAM=1
    cfg_edit "$1" "$2" set; r=$?
    CFG=$O; NORAM=""
    [ $r = 0 ] || return 1
    case "$1=$2" in
    abt=0) say "ABT-Anpassung aus: Touchcontroller behaelt immer die VW-Werte (Messung laeuft weiter)." ;;
    abt=1) say "ABT-Anpassung an: Drag-Schritt/Mehrfachklick nur solange Android Auto vorne ist, danach VW-Werte zurueck." ;;
    log=0) say "Einzelzeilen G/P aus, Zusammenfassung S bleibt." ;;
    log=1) say "Einzelzeilen G/P an: mods/log/aatouch.log." ;;
    beep=0) say "Klickton bei AA-Beruehrung aus." ;;
    beep=1) say "Klickton bei AA-Beruehrung an (VW-Tastenklick bei jedem Aufsetzen des Fingers)." ;;
    *) say "$1=$2 gesetzt." ;;
    esac
    say "Wirkt nach hoechstens 10 s, kein Neustart noetig."
    hmi_on || say "HINWEIS: die HMI-Erweiterung ist noch nicht installiert (Seite AA Schalter)."
    return 0
}

# ---------- Sound-Menue fuer die App-Seite "Sound" in AA (HMI-Erweiterung aasound, mods/config/aasound.cfg) ----------
SOUNDCFG_REL=config/aasound.cfg
sound_get() { O=$CFG; CFG=$M/$SOUNDCFG_REL; cfg_get "$1"; CFG=$O; }
do_sound() {
    need_card
    case "$1=$2" in
    comp=on)  rm -f $XSW/HMI_OFF_aasound.Component; sync 2>/dev/null; log "aasound an"
              say "aasound an (wirkt nach dem naechsten Radiostart)."; return 0 ;;
    comp=off) : > $XSW/HMI_OFF_aasound.Component; sync 2>/dev/null; log "aasound aus"
              say "aasound komplett aus (wirkt nach dem naechsten Radiostart). Die App-Seite Sound zeigt dann nichts mehr."; return 0 ;;
    set=[01]|log=[01]|on=[01]) ;;
    *) say "FEHLER: sound set 0|1, sound log 0|1, sound on 0|1, sound comp on|off"; return 1 ;;
    esac
    [ -f $M/$SOUNDCFG_REL ] || { say "FEHLER: mods/config/aasound.cfg fehlt auf der Karte (kommt mit der HMI-Erweiterung)"; return 1; }
    O=$CFG; CFG=$M/$SOUNDCFG_REL; NORAM=1
    cfg_edit "$1" "$2" set; r=$?
    CFG=$O; NORAM=""
    [ $r = 0 ] || return 1
    case "$1=$2" in
    set=0) say "Sound aus der App: nur anzeigen, Aendern gesperrt." ;;
    set=1) say "Sound aus der App: Aendern erlaubt (gleiche Wege wie das VW-Menue)." ;;
    on=0)  say "aasound ruht: keine Werte, keine Befehle." ;;
    on=1)  say "aasound aktiv." ;;
    *) say "$1=$2 gesetzt." ;;
    esac
    say "Wirkt nach hoechstens 10 s, kein Neustart noetig."
    hmi_on || say "HINWEIS: die HMI-Erweiterung ist noch nicht installiert (Seite AA Schalter)."
    return 0
}

# ---------- Benachrichtigungen + Playlist in der MFA (HMI-Erweiterung aanotif, mods/config/aanotif.cfg) ----------
NOTIFCFG_REL=config/aanotif.cfg
notif_get() { O=$CFG; CFG=$M/$NOTIFCFG_REL; cfg_get "$1"; CFG=$O; }
do_notif() {
    need_card
    k=$1; v=$2
    case "$k=$v" in
    comp=on)  rm -f $XSW/HMI_OFF_aanotif.Component; sync 2>/dev/null; log "aanotif an"
              say "aanotif an (wirkt nach dem naechsten Radiostart)."; return 0 ;;
    comp=off) : > $XSW/HMI_OFF_aanotif.Component; sync 2>/dev/null; log "aanotif aus"
              say "aanotif komplett aus (wirkt nach dem naechsten Radiostart)."; return 0 ;;
    on=[01]|popup=[01]|app=[01]|log=[012]) ;;
    secs=4|secs=8|secs=15) k=popup_s ;;
    width=0|width=20|width=24|width=30) ;;
    *) say "FEHLER: notif on|popup|app 0|1, notif secs 4|8|15, notif width 0|20|24|30, notif log 0|1|2, notif comp on|off"; return 1 ;;
    esac
    [ -f $M/$NOTIFCFG_REL ] || { say "FEHLER: mods/config/aanotif.cfg fehlt auf der Karte (kommt mit der HMI-Erweiterung)"; return 1; }
    O=$CFG; CFG=$M/$NOTIFCFG_REL; NORAM=1
    cfg_edit "$k" "$v" set; r=$?
    CFG=$O; NORAM=""
    [ $r = 0 ] || return 1
    say "$k=$v gesetzt. Wirkt nach hoechstens 10 s, kein Neustart noetig."
    hmi_on || say "HINWEIS: die HMI-Erweiterung ist noch nicht installiert (Seite AA Schalter)."
    return 0
}

# ---------- VW-Fahrzeugmenue fuer die AA-App "Fahrzeug-Einstellungen" (HMI-Erweiterung aasetup, mods/config/aasetup.cfg) ----------
SETUPCFG_REL=config/aasetup.cfg
setup_get() { O=$CFG; CFG=$M/$SETUPCFG_REL; cfg_get "$1"; CFG=$O; }
do_setup() {
    need_card
    case "$1=$2" in
    comp=on)  rm -f $XSW/HMI_OFF_aasetup.Component; sync 2>/dev/null; log "aasetup an"
              say "aasetup an (wirkt nach dem naechsten Radiostart)."; return 0 ;;
    comp=off) : > $XSW/HMI_OFF_aasetup.Component; sync 2>/dev/null; log "aasetup aus"
              say "aasetup komplett aus (wirkt nach dem naechsten Radiostart). Die AA-App Fahrzeug-Einstellungen zeigt dann nichts mehr."; return 0 ;;
    set=[01]|log=[01]|on=[01]) ;;
    *) say "FEHLER: setup set 0|1, setup log 0|1, setup on 0|1, setup comp on|off"; return 1 ;;
    esac
    [ -f $M/$SETUPCFG_REL ] || { say "FEHLER: mods/config/aasetup.cfg fehlt auf der Karte (kommt mit der HMI-Erweiterung)"; return 1; }
    O=$CFG; CFG=$M/$SETUPCFG_REL; NORAM=1
    cfg_edit "$1" "$2" set; r=$?
    CFG=$O; NORAM=""
    [ $r = 0 ] || return 1
    case "$1=$2" in
    set=0) say "Fahrzeug-Einstellungen aus der App: nur anzeigen, Aendern gesperrt." ;;
    set=1) say "Fahrzeug-Einstellungen aus der App: Aendern erlaubt (gleiche Wege wie das VW-Menue)." ;;
    on=0)  say "aasetup ruht: keine Werte, keine Befehle." ;;
    on=1)  say "aasetup aktiv." ;;
    *) say "$1=$2 gesetzt." ;;
    esac
    say "Wirkt nach hoechstens 10 s, kein Neustart noetig."
    hmi_on || say "HINWEIS: die HMI-Erweiterung ist noch nicht installiert (Seite AA Schalter)."
    return 0
}

# Regeln in aakeys.cfg: aktiv "<T:K> = ...", abgeschaltet "#OFF <T:K> = ..."
keys_rules() {  # Ausgabe je Regel: <T:K>|on/off|<Kommentar oder Aktion>
    awk '{ l=$0; sub(/\r$/, "", l); st="on"
           if (substr(l, 1, 5) == "#OFF ") { st="off"; l=substr(l, 6) }
           if (l !~ /^[*x0-9]+:[0-9]+[ \t]*=/) next
           k=l; sub(/[ \t]*=.*/, "", k); d=l; c=index(d, "#")
           if (c > 0) d=substr(d, c+1); else { sub(/^[^=]*=[ \t]*/, "", d) }
           gsub(/["]/, "", d); sub(/^[ \t]+/, "", d); print k "|" st "|" substr(d, 1, 40) }' "$M/$KEYCFG_REL" 2>/dev/null
}
keys_rule() {  # keys_rule <T:K> on|off
    case "$2" in on|off) ;; *) say "FEHLER: keys rule <T:K> on|off"; return 1 ;; esac
    F=$M/$KEYCFG_REL
    [ -f $F ] || { say "FEHLER: mods/config/aakeys.cfg fehlt"; return 1; }
    awk -v k="$1" -v w="$2" '
    function hit(t) { return substr(t, 1, length(k)) == k && substr(t, length(k)+1, 1) ~ /[ \t=]/ }
    { l=$0; o=l; off=0; if (substr(l, 1, 5) == "#OFF ") { off=1; l=substr(l, 6) }
      if (hit(l)) { n++; if (w == "off") print "#OFF " l; else print l; next }
      print o }
    END { if (!n) exit 3 }' $F > $F.part
    r=$?
    [ $r = 3 ] && { rm -f $F.part; say "FEHLER: keine Regel $1 in mods/config/aakeys.cfg"; return 1; }
    [ $r = 0 ] || { rm -f $F.part; say "FEHLER: aakeys.cfg nicht schreibbar"; return 1; }
    mv -f $F.part $F && sync 2>/dev/null
    log "aakeys Regel $1 $2"
    say "Regel $1: $2 (wirkt nach hoechstens 10 s)."
    return 0
}

# ---------- AA-Fahrzeug-App (mods/aaapp, hmi-ext aaapp) ----------
# Startet die Schleife aus aaapp.sh --boot (Bruecke + Firewall + Bluetooth-PAN), wie beim Radiostart.
# So wirkt "Fahrzeug-App an" sofort, ohne Neustart. Laeuft sie schon, passiert nichts.
app_loop() {
    mkdir -p $RUN/aaapp 2>/dev/null
    L=$(cat $RUN/aaapp/loop.pid 2>/dev/null)
    if [ -n "$L" ] && kill -0 $L 2>/dev/null; then return 0; fi
    ksh $M/aaapp/aaapp.sh --boot </dev/null >>$M/log/aaapp.log 2>&1 &
    sleep 2
}
do_app() {
    need_card
    A=$M/aaapp/aaapp.sh
    [ -f $A ] || { say "FEHLER: mods/aaapp/aaapp.sh fehlt auf der Karte"; return 1; }
    case "$1" in
    on)  sw_set ENABLE_AAAPP on; app_loop
         say "AA-Fahrzeug-App an, ohne Neustart: Bruecke und Bluetooth-Ueberwachung laufen ($(ksh $A status | awk 'NR==1')). Werte kommen, sobald die HMI-Erweiterung mit aaapp aktiv ist (bis 10 s)." ;;
    off) sw_set ENABLE_AAAPP off; ksh $A stop >> $M/log/aaapp.log 2>&1
         say "AA-Fahrzeug-App aus (Bruecke beendet, Firewall-Regel entfernt)." ;;
    status) ksh $A status; return 0 ;;
    rdk|pan) case "$2" in 0|1) ;; *) say "FEHLER: app $1 0|1"; return 1 ;; esac
         F=$M/aaapp.cfg
         [ -f $F ] || { say "FEHLER: mods/aaapp.cfg fehlt"; return 1; }
         awk -v k="$1" -v v="$2" '$0 ~ "^" k "=" { print k "=" v; n=1; next } { print } END { if (!n) print k "=" v }' $F > $F.part && mv -f $F.part $F && sync 2>/dev/null
         if [ "$1" = rdk ]; then say "Reifendruck-SET aus der App: $( [ "$2" = 1 ] && echo erlaubt || echo gesperrt) (wirkt nach hoechstens 10 s)."
         elif [ "$2" = 1 ]; then say "Verbindung ueber Bluetooth: Am Handy Bluetooth-Tethering einschalten. Das Radio verbindet sich innerhalb 1 Minute (oder 'PAN jetzt verbinden')."
              sw_on ENABLE_AAAPP || say "Achtung: Die Fahrzeug-App selbst ist noch aus. Oben 'Fahrzeug-App ... (waehlen = an)' waehlen, kein Neustart noetig."
         else say "Bluetooth-PAN aus, App nur noch ueber WLAN."; fi ;;
    cmd) case "$2" in pan_connect|bt_info|ping) ;; *) say "FEHLER: app cmd pan_connect|bt_info|ping"; return 1 ;; esac
         R=$RUN/aaapp
         sw_on ENABLE_AAAPP || { say "Die Fahrzeug-App ist aus. Erst oben 'Fahrzeug-App (ENABLE_AAAPP): aus (waehlen = an)' waehlen, dann diesen Eintrag nochmal. Kein Neustart noetig."; return 1; }
         [ -d $R ] || app_loop
         ID=m$$; echo "$ID $2" > $R/cmd.tmp && mv -f $R/cmd.tmp $R/cmd.txt
         i=0
         while [ $i -lt 6 ]; do
             sleep 1; i=$((i+1))
             A=$(awk -v id="$ID" '$1 == id { sub(/^[^ ]+ /, ""); print; exit }' 2>/dev/null < $R/res.txt)
             [ -n "$A" ] && { say "$A"; return 0; }
         done
         say "Keine Antwort von aaapp (HMI-Erweiterung mit aaapp installiert und Fahrzeug-App an?)" ; return 1 ;;
    *) say "FEHLER: app on|off|status|rdk 0|1|pan 0|1|cmd <befehl>"; return 1 ;;
    esac
    return 0
}

# ---------- Bluetooth-Telefonie Breitband (mods/bin/btaudio) ----------
# btaudio.sh status: Zeilen firmware=, wbs_aktiv=, hook=laeuft|aus, schalter=
btwb_state() {
    [ -f $XBIN/btaudio/btaudio.sh ] || { echo "fehlt"; return 2; }
    ksh $XBIN/btaudio/btaudio.sh status 2>&1 | awk -F= '$1=="hook" {h=$2} $1=="wbs_aktiv" {w=substr($2,1,1)} $1=="firmware" {f=$2}
        $1=="monitor" {m=substr($2,1,6)}
        END { if (f != "ok") print "Firmware passt nicht"; else print "Monitor " (m=="laeuft" ? "laeuft" : "aus") ", letztes Gespraech WBS=" w }'
}
do_btwb() {
    need_card
    [ -f $XBIN/btaudio/btaudio.sh ] || { say "FEHLER: mods/bin/btaudio fehlt auf der Karte"; return 1; }
    case "$1" in
    on|off)
        say "Breitband-Telefonie laeuft ab Werk (btaudio v2, kein Hook mehr). Es gibt nichts umzuschalten." ;;
    dts)
        ksh $XBIN/btaudio/btaudio.sh dts 2>&1 | awk 'NR <= 6'
        say "Telefon-Trace gesichert nach mods/log/btdts (bitte mit mods/log schicken)." ;;
    status)
        ksh $XBIN/btaudio/btaudio.sh status 2>&1 | awk 'NR <= 8'
        echo "WBS aktiv=1 waehrend eines Gespraechs = Breitband (mSBC 16 kHz). Verlauf: mods/log/btaudio.log" ;;
    *) say "FEHLER: btwb status|dts"; return 1 ;;
    esac
}

# ---------- WLAN ohne Zuendung (mods/bin/wlanign) ----------
# wlanign.sh status: Ausgabe "on (pid N)" / "off (pid N)" / Fehlertext, Exit 0 an, 1 aus, 2 Fehler
wlanign_state() {
    [ -f $XBIN/wlanign/wlanign.sh ] || { echo "fehlt"; return 2; }
    ksh $XBIN/wlanign/wlanign.sh status 2>&1 | awk 'NR==1 { gsub(/["]/, ""); print substr($0, 1, 40) }'
}
do_wlanign() {
    need_card
    [ -f $XBIN/wlanign/wlanign.sh ] || { say "FEHLER: mods/bin/wlanign fehlt auf der Karte"; return 1; }
    case "$1" in
    on)
        sw_set WLAN_NO_IGNITION on
        ksh $XBIN/wlanign/wlanign.sh on 2>&1
        say "WLAN ohne Zuendung: an (Schalter WLAN_NO_IGNITION, auch nach Neustart)." ;;
    off)
        sw_set WLAN_NO_IGNITION off
        ksh $XBIN/wlanign/wlanign.sh off 2>&1
        say "WLAN ohne Zuendung: aus." ;;
    status)
        echo "WLAN ohne Zuendung: $(wlanign_state)"
        [ -f $XSW/WLAN_NO_IGNITION ] && echo "Schalter beim Radiostart: an" || echo "Schalter beim Radiostart: aus"
        return 0 ;;
    *) say "FEHLER: wlanign on|off|status"; return 1 ;;
    esac
    echo "Zustand jetzt: $(wlanign_state)"
    say "Wirkt ab dem naechsten Klemmenwechsel (Zuendung aus/an) oder Radio-Neustart."
    return 0
}

# ---------- CarPlay (CP1, mods/config/cp.cfg) ----------
CPCFG_REL=config/cp.cfg
CPR=$RUN/cp
cp_get() { O=$CFG; CFG=$M/$CPCFG_REL; cfg_get "$1"; CFG=$O; }
cp_starter_on() { [ -f $BIN/CarPlay.oem ] && grep -q "SD-Overlay CarPlay-Starter" $BIN/CarPlay 2>/dev/null; }
apple_usb() { lsusb 2>/dev/null | awk '$1=="Vendor"{ if (tolower($3)=="0x05ac") f=1 } END{exit f?0:1}'; }
cp_allowed() {
    case "$1=$2" in
    fps=30|fps=60|video=[01]|vsync=[01]|buffers=[23]|copy=[03]|rxprio=[01]|profile=[01]) return 0 ;;
    prio=*) case "$2" in 1[0-9]|2[0-9]|3[0-9]|40) return 0 ;; esac ;;
    esac
    return 1
}
cp_restart() {
    OLD=$(pids_of CarPlay)
    rm -f $CPR/ready $CPR/fallback 2>/dev/null       # Starter liest mods/bin/cp beim naechsten Start neu
    if [ -z "$OLD" ]; then say "CarPlay laeuft gerade nicht: Einstellungen gelten beim naechsten Start."; return 0; fi
    if [ "$1" != force ] && command -v lsusb >/dev/null 2>&1 && apple_usb; then
        say "iPhone ist verbunden: erst abziehen, dann 'CarPlay neu starten' waehlen (oder 'sofort')."
        return 0
    fi
    slay -f -Q CarPlay >/dev/null 2>&1
    n=0; new=""
    while [ $n -lt 20 ]; do
        sleep 1; n=$((n+1)); new=$(pids_of CarPlay)
        [ -n "$new" ] && [ "$new" != "$OLD" ] && break
    done
    if [ -n "$new" ] && [ "$new" != "$OLD" ]; then
        say "CarPlay neu gestartet nach ${n}s (PID ${new% }): $(cat $CPR/variant 2>/dev/null || echo OEM)"
    else
        say "FEHLER: CarPlay nach 20 s nicht neu gestartet. Radio neu starten."; return 1
    fi
}
do_cp() {
    need_card
    case "$1" in
    set|unset)
        [ -f $M/$CPCFG_REL ] || { say "FEHLER: mods/config/cp.cfg fehlt auf der Karte"; return 1; }
        if [ "$1" = set ]; then cp_allowed "$2" "$3" || { say "FEHLER: CarPlay $2=$3 nicht erlaubt"; return 1; }; fi
        O=$CFG; CFG=$M/$CPCFG_REL; NORAM=1
        if [ "$1" = set ]; then cfg_edit "$2" "$3" set; else cfg_edit "$2" "" unset; fi; r=$?
        CFG=$O; NORAM=""
        [ $r = 0 ] || return 1
        log "CarPlay $1 $2 $3"
        say "CarPlay: $2 $( [ "$1" = set ] && echo "= $3" || echo "= Standard des Radios"). Wirkt nach 'CarPlay neu starten'."
        if [ "$1" = set ] && [ "$2" = prio ] && [ "$3" -gt 13 ] && [ "$(cp_get rxprio)" != 1 ]; then
            say "HINWEIS: mit prio ueber 13 bitte auch rxprio=1 (Audio ueber dem Bild-Thread)."
        fi
        return 0 ;;
    enable)  sw_set ENABLE_CP "$2"; log "ENABLE_CP $2"; say "CarPlay-Mods (ENABLE_CP): $2. Wirkt nach 'CarPlay neu starten'." ;;
    install) sw_set UNINSTALL_CP_STARTER off; sw_set INSTALL_CP_STARTER on; sw_clean INSTALL_CP_STARTER
             say "CarPlay-Starter wird beim naechsten Radiostart installiert (danach startet CarPlay ueber den Starter)." ;;
    uninstall) sw_set INSTALL_CP_STARTER off; sw_set UNINSTALL_CP_STARTER on; sw_clean UNINSTALL_CP_STARTER
             say "CarPlay-Starter wird beim naechsten Radiostart entfernt (Original zurueck)." ;;
    restart) cp_restart "$2" ;;
    status)
        cp_starter_on && echo "Starter:   installiert" || echo "Starter:   nicht installiert (Seite CarPlay: 'Starter installieren')"
        sw_on ENABLE_CP && echo "ENABLE_CP: an" || echo "ENABLE_CP: aus"
        echo "Geladen:   $(cat $CPR/variant 2>/dev/null || echo 'OEM / noch nicht gestartet')$( [ -f $CPR/fallback ] && echo '  (RUECKFALL auf OEM nach wiederholtem Start)')"
        P=$(pids_of CarPlay); echo "CarPlay-PID: ${P:-keine}"
        echo "cp.cfg (Karte, aktive Werte):"
        [ -f $M/$CPCFG_REL ] && awk '{ sub(/\r$/, "") } /^[ \t]*#/ || /^[ \t]*$/ { next } { print "   " $0 }' $M/$CPCFG_REL ;;
    *) say "FEHLER: cp set|unset|enable|install|uninstall|restart|status"; return 1 ;;
    esac
    return 0
}

# ---------- Neustart ----------
restart_now() {
    OLD=$1
    slay AndroidAuto >/dev/null 2>&1
    n=0; new=""
    while [ $n -lt 20 ]; do
        sleep 1; n=$((n+1))
        new=$(pids_of AndroidAuto)
        [ -n "$new" ] && [ "$new" != "$OLD" ] && break
    done
    if [ -n "$new" ] && [ "$new" != "$OLD" ]; then
        rm -f $MD/pending
        say "Android Auto neu gestartet nach ${n}s (PID ${new% }), Variante $(ram_variant)."
    else
        say "FEHLER: Android Auto nach 20 s nicht neu gestartet. Radio neu starten."
        return 1
    fi
}

do_restart() {
    OLD=$(pids_of AndroidAuto)
    if [ -z "$OLD" ]; then
        say "Android Auto laeuft gerade nicht: Aenderungen gelten beim naechsten Start."
        return 0
    fi
    if [ "$1" = force ]; then
        say "Android Auto wird jetzt neu gestartet (erzwungen). Telefon danach neu einstecken."
        restart_now "$OLD"; return
    fi
    if command -v lsusb >/dev/null 2>&1 && aoa_active; then
        if [ -f $MD/watch.pid ] && kill -0 $(cat $MD/watch.pid) 2>/dev/null; then
            say "Neustart ist schon vorgemerkt: Telefon abziehen, dann startet Android Auto neu."
            return 0
        fi
        say "Telefon ist im Android-Auto-Modus verbunden."
        say ">> Telefon jetzt abziehen: Android Auto startet dann automatisch neu."
        say "   Danach wieder einstecken. (Oder 'sofort neu starten' waehlen.)"
        (
            q=0; i=0
            while [ $i -lt 600 ]; do
                sleep 3; i=$((i+1))
                [ "$(pids_of AndroidAuto)" = "$OLD" ] || { log "Watcher: AA inzwischen anders neu gestartet"; break; }
                if aoa_active; then q=0; else q=$((q+1)); fi
                [ $q -ge 2 ] && { log "Watcher: Telefon getrennt, Neustart"; restart_now "$OLD"; break; }
            done
            rm -f $MD/watch.pid
        ) </dev/null >/dev/null 2>&1 &
        echo $! > $MD/watch.pid
        return 0
    fi
    say "Android Auto wird neu gestartet ..."
    restart_now "$OLD"
}

# ---------- Status ----------
do_status() {
    echo "Karte:      ${SD:-nicht gefunden}"
    [ -n "$SD" ] || return 0
    P=$(pids_of AndroidAuto); P=${P% }
    # Paketstand (SD-<n>) und AA-Binaervariante (RC<n>-AA..) sind zwei getrennte Zaehlungen
    PK=$(cat $RUN/paket 2>/dev/null)
    [ -n "$PK" ] || PK=$(awk -F': *' '/^Paket:/ { print $2; exit }' < $SD/VERSION.txt 2>/dev/null)
    echo "Paketstand: ${PK:-unbekannt}"
    echo "AA-Variante: $(ram_variant)   (laeuft, AA-PID ${P:-keine})"
    [ -f $MD/pending ] && echo ">> Aenderungen ausstehend: 'Aenderungen anwenden' waehlen (AA-Neustart)."
    echo "AA-Variante beim naechsten Start: $(card_variant)"
    starter_on && echo "Starter:    installiert ($(grep -o 'STARTER_VERSION=[0-9]*' $BIN/AndroidAuto 2>/dev/null))" || echo "Starter:    nicht installiert (Link-Modus)"
    echo "Protokoll:  $(cat $RUN/proto 2>/dev/null || echo 'OEM 1.3')"
    S=""; for n in DUMPER WATCH DIAG BT_PERSIST AUTO_REBOOT ENABLE_SSH HIDE_STATUS AA_NO_RESTART AA_FORCE_RESTART INSTALL_HMI_EXT UNINSTALL_HMI_EXT INSTALL_STARTER AA_PROTO; do sw_on $n && S="$S $n"; done
    echo "Schalter:  ${S:- keine}"
    hmi_on && echo "HMI-Erweiterung: installiert" || echo "HMI-Erweiterung: nicht installiert"
    if command -v lsusb >/dev/null 2>&1 && aoa_active; then echo "Telefon:    im Android-Auto-Modus verbunden"; else echo "Telefon:    keins im AA-Modus"; fi
    # Link-Diagnose (App -> Dongle -> Radio): Hook-Zeile aus aa6.log statt nur der letzten 60 Zeilen
    F6=$M/log/$(logname aa6 aa6.log)
    if [ -f "$F6" ]; then
        HK=$(awk '/ I lib=.* hooks=/ { h=$0 } END { print h }' < "$F6")
        HE=$(awk '/ E hook not set/ { n++; l=$0 } END { if (n) print n " x, zuletzt: " l }' < "$F6")
        echo "AA-Hooks:   ${HK:-keine Zeile 'I lib=... hooks=' in $(logname aa6 aa6.log)}"
        [ -n "$HE" ] && echo "Hook-Fehler: $HE (step 3 = Kanal-0-Wrapper fehlt: kein App-Link)"
    fi
    FL=$M/log/$(logname link aalink.log)
    if [ -f "$FL" ]; then
        awk '/ L #/ { l++ } / B op=/ { b++; lb=$0 } / E / { e++; le=$0 } END { printf "App-Link:   %d Text, %d Binaer, %d abgelehnt\n", l, b, e; if (lb != "") print "  letzte Binaeranfrage: " lb; if (le != "") print "  letzte Ablehnung: " le }' < "$FL"
    else
        echo "App-Link:   $(logname link aalink.log) fehlt (keine Nachricht der App im Radio angekommen)"
    fi
    echo "aa.cfg (Karte, aktive Werte):"
    [ -f "$CFG" ] && awk '{ sub(/\r$/, "") } /^[ \t]*#/ || /^[ \t]*$/ { next } { print "   " $0 }' "$CFG"
    case "$(cfg_get copy)" in 4) echo "Hinweis: copy=4 (Zero-Copy) aktiv, wirkt ab RC19. Bei Abstuerzen in Fahrt copy=3 waehlen." ;; esac
    [ -f $MD/watch.pid ] && kill -0 $(cat $MD/watch.pid) 2>/dev/null && echo "Neustart vorgemerkt: wartet aufs Abziehen des Telefons."
    return 0
}

# ---------- GEM-Seite erzeugen ----------
# GEM liest /extbin/apps/GEM/*.esd bei jedem Oeffnen neu. zz_AA-Mods.esd dort ist ein
# Link auf $ESD (install-menu.sh). Bei einem Lesefehler bricht GEM nur die Dateien
# NACH der fehlerhaften ab: "zz_" sortiert hinter alle OEM-Dateien.
E=""
# Katalog-Modus (menu.sh catalog, CAT=1): dieselben Aufrufe schreiben Zeilen fuer die
# AA-Fahrzeug-App statt ESD. Unterseiten (Eltern nicht AA-Mods) werden zu EINER
# Auswahlzeile i|..., der mit "<- aktiv/gewaehlt" markierte Eintrag ist der aktuelle Wert.
CAT=""; C_SKIP=""; C_T=""; C_CUR=""; C_L=""; C_G=""; C_HUBS="|AA-Mods|Main|"
cclean() { echo "$1" | awk '{ sub(/ +<- .*$/, ""); gsub(/[|;]/, ","); gsub(/=/, ":"); sub(/^ +/, ""); sub(/ +$/, ""); gsub(/  +/, " "); print }'; }
cat_flush() {
    [ -n "$C_T" ] && echo "i|$C_T|${C_CUR:-?}|$C_L"
    C_T=""; C_CUR=""; C_L=""; C_G=""
}
# Titel fuer automatisch gebildete Gruppen "<befehl> <schluessel> <wert>" (Eintraege mit "(schluessel=wert)")
ctitle() {
    case "$1" in
    "nav test") echo "Pfeiltest" ;; "nav dir_cw") echo "Pfeilrichtung" ;; "nav force_rg") echo "Pfeile oder Kompass" ;;
    "nav dest") echo "Ziel-Entfernung + Restzeit" ;; "nav bargraph") echo "Annaeherungsbalken" ;; "nav leave") echo "Nach Zielende Navi-Seite verlassen" ;; "nav resend") echo "Pfeil nachsenden" ;; "nav predict") echo "Entfernung mitzaehlen" ;; "nav rb_guess") echo "Kreisverkehr ohne Winkel" ;;
    "app pan") echo "Verbindung" ;; "app rdk") echo "Reifendruck-SET aus der App" ;;
    *) echo "$1" | awk '{ print $NF }' ;;
    esac
}
item() {  # item "<label>" "<argumente fuer menu.sh>"
    if [ -n "$CAT" ]; then
        [ -n "$C_SKIP" ] && return 0
        if [ -n "$C_T" ] && [ -z "$C_G" ]; then  # Gruppe aus einer Unterseite
            l=$(cclean "$1")
            case "$1" in *"<- aktiv"*|*"<- gewaehlt"*) C_CUR=$l ;; esac
            C_L="$C_L${C_L:+;}$l=$2"
            return 0
        fi
        case "$1" in
        *": AN   (waehlen = aus)"|*": aus   (waehlen = an)")  # Ein/Aus-Eintrag -> Auswahl an/aus
            case "$2" in *" on"|*" off") ;; *) cat_flush; echo "a|$(cclean "$1")|$2"; return 0 ;; esac
            cat_flush
            b=${2% *}
            case "$1" in *": AN   (waehlen = aus)") c=an; t=${1%: AN   (waehlen = aus)} ;; *) c=aus; t=${1%: aus   (waehlen = an)} ;; esac
            echo "i|$(cclean "$t")|$c|an=$b on;aus=$b off"
            return 0 ;;
        *"("*"="*")"*)  # Eintraege "... (schluessel=wert)" mit Args "<befehl> <schluessel> <wert>" zusammenfassen
            g=${2% *}
            case "$g" in *" "*)
                [ "$C_G" = "$g" ] || { cat_flush; C_G=$g; C_T=$(ctitle "$g"); }
                l=$(echo "$1" | awk '{ sub(/ +<- .*$/, ""); sub(/ *\([^()]*=[^()]*\) *$/, ""); print }')
                l=$(cclean "$l")
                case "$1" in *"<- aktiv"*) C_CUR=$l ;; esac
                C_L="$C_L${C_L:+;}$l=$2"
                return 0 ;;
            esac ;;
        esac
        cat_flush
        echo "a|$(cclean "$1")|$2"
        return 0
    fi
    { echo 'script'; echo "value sys 1 0x0102 \"$ME $2\""; echo "label \"$1\""; echo; } >> $E
}
# printf gibt es auf dem Radio nicht (Geraetebefund 30.11.2026), deshalb nur echo ohne Escapes
scr() {
    if [ -n "$CAT" ]; then
        cat_flush
        case "$C_HUBS" in
        *"|$2|"*)
            C_SKIP=""
            case "$1" in "AA Logs"|Backup*|"Touch-Messung"*|"AA Netzwerk"*|"AA Tasten"*|"AA Kombi-Werte"*) C_SKIP=1; return 0 ;; esac
            echo "p|$(cclean "$1" | awk '{ sub(/:.*$/, ""); print }')" ;;
        *)  [ -n "$C_SKIP" ] && return 0
            C_T=$(cclean "$1" | awk '{ sub(/:[^:]*$/, ""); sub(/^AA /, ""); print }') ;;
        esac
        return 0
    fi
    { echo '#######################'; echo "screen \"$1\" \"$2\""; echo '#######################'; echo; } >> $E
}
# Verteilerseite: im GEM eine Seite mit Unterseiten, im Katalog unsichtbar (ihre Unterseiten
# werden eigene Seiten). hub_add meldet nur eine Seite an, deren Unterseiten eigene Seiten sind.
hub_add() { C_HUBS="$C_HUBS$1|"; }
hub() {  # hub <name> <eltern>
    hub_add "$1"
    if [ -n "$CAT" ]; then cat_flush; C_SKIP=""; return 0; fi
    scr "$1" "$2"
}
# Hinweiszeile (nur Katalog)
note() { [ -n "$CAT" ] && [ -z "$C_SKIP" ] && { cat_flush; echo "n|$(cclean "$1")"; }; return 0; }
mark() { [ "$1" = "$2" ] && echo "   <- aktiv"; }
# Beschriftung der Werte fuer die AA-6.x-Schalter (GEM und Katalog)
chint() {
    case "$1=$2" in
    touch=0) echo " aus" ;; touch=1) echo " abbrechen (CANCEL)" ;; touch=2) echo " loslassen statt Abbruch" ;;
    touch_to=4000) echo " an (nach 4 s ohne Ereignis)" ;;
    ui=0|guid48=0|bye=0|myou=0|radio=0|cmedia=0) echo " aus" ;; radio=1) echo " nur mitschreiben" ;; huui=0|trace=0|vr_media=0|ping_to=0|fuel=0|gps_lead=0|gps_rate=0|phone_gps=0|nav_back=0|compass=0|call_avail=0|sdu=0|ui_upd=0|car=0|link=0|logbuf=0|cpu=0|jitter=0|plat=0|pace=0|vim=0|guidduck=0) echo " aus" ;; guidduck=1) echo " an: Musik bei Ansage leiser statt Pause (ab RC56)" ;; vkeep=0) echo " aus: Video wird bei jeder Rueckkehr neu aufgebaut (OEM)" ;; vkeep=60) echo " 1 min" ;; vkeep=300) echo " 5 min (Standard)" ;; vkeep=900) echo " 15 min" ;; par=10000) echo " quadratisch (wie Radio)" ;; par=11800) echo " Tastatur breit, mit dpi 130 (empfohlen)" ;; par=10900) echo " halber Weg" ;; par=8500) echo " Gegenrichtung (nur Test)" ;; vim=1) echo " Fahrstatus, Gang P, Handbremse" ;; vim=2) echo " + Tempo und Gyro 0 (Standard)" ;; vim=3) echo " + GPS-Tempo/Kurs 0 (wie aa-proxy)" ;; pace=*) echo " ${1#pace=} ms spaeter, gleichmaessiger" ;; jitter=1) echo " an" ;; tlat=1) echo " an (tlat.log)" ;; dr=0) echo " aus (wie RC62)" ;; sysaudio=0) echo " aus: Handy mischt selbst (wie RC62)" ;; sysaudio=1) echo " an: eigener Kanal, ins AA-Audio gemischt" ;; dr=1) echo " an: Lenkwinkel + Tempo ans Handy" ;; dr=2) echo " an, Lenkwinkel gespiegelt" ;; tlat=0) echo " aus" ;; compass=1|call_avail=1|sdu=1|ui_upd=1|car=1|link=1|logbuf=1) echo " an" ;; cpu=1) echo " AA Kern 2, HMI Kern 1" ;; cpu=2) echo " AA Kern 1, HMI Kern 2" ;; nav_back=1) echo " nur bei aktiver Zielfuehrung" ;; nav_back=2) echo " immer" ;; gps_rate=1) echo " wie das Radio liefert" ;; gps_rate=*) echo " Meldungen pro Sekunde" ;; gps_lead=*) echo " ms voraus" ;; phone_gps=1) echo " Handy-GPS statt Auto-GPS" ;; phone_gps=2) echo " Handy-GPS, auch ohne Gyro vom Auto" ;; vr_media=1) echo " an" ;; ping_to=*) echo " ms" ;; fuel=1) echo " Benzin" ;; fuel=3) echo " Diesel" ;; fuel=7) echo " Autogas" ;; fuel=8) echo " Erdgas" ;; trace=1) echo " an (alle Kanaele, aatrace.log)" ;; huui=1) echo " nur mitschreiben" ;; huui=2) echo " mitschreiben und bestaetigen" ;; radio=2) echo " antworten, Senderliste (ab RC34)" ;; radio=3) echo " v2, Pfeile springen Sender (ab RC51)" ;; radio=4) echo " v2, Pfeile stimmen Frequenz durch (ab RC53)" ;; ui=1|guid48=1|bye=1) echo " an" ;; cmedia=1) echo " an (anmelden und loggen)" ;;
    ui_theme=0) echo " automatisch" ;; ui_theme=1) echo " hell" ;; ui_theme=2) echo " dunkel" ;;
    ui_t=0) echo " kein Rand" ;; ui_t=*) echo " Pixel Rand oben" ;;
    ui_hide=0) echo " alles zeigen" ;; ui_hide=1) echo " Uhr aus" ;; ui_hide=3) echo " Uhr + Akku aus" ;; ui_hide=7) echo " Uhr + Akku + Empfang aus" ;;
    myou=2) echo " Version 2" ;; myou=3) echo " Version 3" ;;
    esac
}
CPARENT="AA Einstellungen"

choices() {  # choices <schluessel> <titel> <standardtext> <werte...>
    k=$1; t=$2; d=$3; shift 3
    cur=$(cfg_get $k)
    km=$(key_min $k); ab=""; [ "$CN" -ge "$km" ] 2>/dev/null || ab=" (erst ab RC$km)"
    if [ -n "$CAT" ]; then
        cat_flush
        L=""
        for v in "$@"; do
            x=""
            case "$k=$v" in
            copy=4)    x=" Zero-Copy (Absturz in Fahrt!)" ;;
            rxprio=22) x=" empfohlen" ;;
            afocus=0)  x=" aus" ;; afocus=1) x=" kurz melden" ;; afocus=2) x=" sofort antworten (empfohlen)" ;; afocus=3) x=" beides" ;;
            gps=0) x=" aus" ;; gps=1) x=" Auto-Position nach gps.log" ;;
            bt=0) x=" aus" ;; bt=1) x=" Pairing und Kanaele nach bt.log" ;;
            *) x=$(chint "$k" "$v") ;;
            esac
            L="$L${L:+;}$(cclean "$v$x")=set $k $v"
        done
        echo "i|$(cclean "$t$ab")|${cur:-Standard}|$L;Standard ($(cclean "$d"))=unset $k"
        return 0
    fi
    scr "AA $t: ${cur:-Standard}$ab" "$CPARENT"
    for v in "$@"; do
        x=""
        case "$k=$v" in
        copy=4)    x=" Zero-Copy (ab RC19, Test)" ;;
        rxprio=22) x=" (empfohlen, ueber prio=21)" ;;
        afocus=0)  x=" aus" ;;
        afocus=1)  x=" Verlust als kurz melden (ab RC26)" ;;
        afocus=2)  x=" sofort mit VW-Fokus antworten (ab RC27, empfohlen)" ;;
        afocus=3)  x=" beides (ab RC27)" ;;
        gps=0)     x=" aus" ;;
        gps=1)     x=" Auto-Position an AA nach gps.log loggen (ab RC28)" ;;
        bt=0)      x=" aus" ;;
        bt=1)      x=" Pairing, Geraetename, Kanaele nach bt.log (ab RC29)" ;;
        *)         x=$(chint "$k" "$v") ;;
        esac
        item "$k = $v$x$(mark "$cur" "$v")" "set $k $v"
    done
    item "Standard des Radios ($d)$( [ -z "$cur" ] && echo '   <- aktiv')" "unset $k"
}

do_gen() {
    if [ -z "$CAT" ]; then
        mkdir -p $MD 2>/dev/null
        E=$ESD.part
        : > $E || return 1
        echo "# Automatisch erzeugt von mods/bin/menu/menu.sh ($(date 2>/dev/null)). Nicht von Hand aendern." >> $E
    else
        mkdir -p $MD 2>/dev/null
    fi
    RV=$(ram_variant)
    scr "AA-Mods" "Main"
    if [ -z "$SD" ] || [ ! -d "$XBIN/aa" ]; then
        item "SD-Karte nicht gefunden (Status)" "status"
    else
        CV=$(card_variant); CN=$(vnum $CV)
        item "Status anzeigen  (Variante: $RV)" "status"
        if [ -f $MD/pending ]; then
            item ">> Aenderungen anwenden (AUSSTEHEND): AA neu starten" "restart"
        else
            item ">> Aenderungen anwenden: Android Auto neu starten" "restart"
        fi
        item "   sofort neu starten (auch mit Telefon)" "restart force"
        [ -f $XBIN/btpers/btpers.sh ] && item "Bluetooth-Kopplung jetzt sichern" "btflush"
        # Seiten kurz halten (max. ca. 10 Eintraege), wichtige Aktionen oben, Rest in Verteilerseiten:
        # AA-Mods -> Variante | Einstellungen | Schalter | Module | Logs

        scr "AA Variante: $CV" "AA-Mods"
        [ -n "$CAT" ] && { note "Gewaehlt: $CV, aktiv: $RV. Wirkt nach Neustart von Android Auto."; C_T="AA-Variante"; C_CUR=$CV; }
        variants > $MD/variants.lst 2>/dev/null
        vi=0
        while read nr n; do
            vi=$((vi+1))
            l=$n
            [ "$n" = "$RV" ] && l="$l   <- aktiv"
            [ "$n" = "$CV" ] && [ "$n" != "$RV" ] && l="$l   <- beim naechsten Start"
            item "$l" "variant $n"
        done < $MD/variants.lst
        l="OEM (Original, ohne Mod)"; [ "$CV" = OEM ] && l="$l   <- gewaehlt"
        item "$l" "variant OEM"
        [ -n "$CAT" ] && C_CUR=$CV

        hub "AA Einstellungen" "AA-Mods"
        item "Stabile Werte setzen (RC17: dpi 110, credits 4, copy 3)" "defaults"
        scr "AA Bild und Leistung" "AA Einstellungen"
        CPARENT="AA Bild und Leistung"
        choices dpi DPI "160" 100 110 120 125 130 135 140 160
        choices par "Pixel-Seitenverhaeltnis par (RC55, Tastatur)" "aus" 8500 10000 10900 11800
        item "Tastatur breit setzen (RC55: dpi 130, par 11800)" "kbd on"
        choices credits Credits "4" 1 2 4 8
        choices fps FPS "60" 30 60
        choices copy "Bildkopie copy" "0" 0 1 2 3 4
        choices vsync VSync "1" 0 1
        choices buffers Bildpuffer "2" 2 3
        choices prio "Render-Prioritaet" "OEM" 15 21 25
        choices rxprio "USB-Empfang-Prioritaet rxprio" "aus" 20 22 25

        case "$(cfg_get hu_model)" in "Desktop Head Unit") ID=Google ;; "") ID=Radio ;; *) ID=eigene ;; esac
        scr "AA Kennung: $ID" "AA Bild und Leistung"
        item "Google Desktop Head Unit$( [ $ID = Google ] && echo '   <- aktiv')" "ident google"
        item "Radio (Volkswagen / Delphi)$( [ $ID = Radio ] && echo '   <- aktiv')" "ident vw"

        P=$(cat $RUN/proto 2>/dev/null); [ -n "$P" ] || P=OEM
        scr "AA Protokoll: $P" "AA Bild und Leistung"
        item "OEM 1.3$( [ $P = OEM ] && echo '   <- aktiv')" "proto off"
        if [ "$CN" -ge 21 ]; then pn=""; else pn=" (nur mit RC21+)"; fi
        [ -f $XBIN/aa/lib/libautoreceiver.so.1.v62 ] && item "6.2 (neuestes, Telefon nimmt sein Maximum)$pn$( [ $P = 6.2 ] && echo '   <- aktiv')" "proto 62"

        scr "AA Audio und Logger" "AA Einstellungen"
        CPARENT="AA Audio und Logger"
        choices afocus "Audiofokus afocus" "aus" 0 1 2 3
        [ "$(vnum $(card_variant))" -ge 56 ] 2>/dev/null && choices guidduck "Navi-Ansage: Musik leiser statt Pause guidduck (RC56)" "aus" 0 1
        choices media "Medien-Infos media" "aus" 0 1
        choices gps "GPS-Logger gps" "aus" 0 1
        choices bt "Bluetooth-/Kanal-Logger bt" "aus" 0 1
        choices profile "Profil-Log" "aus" 0 1
        choices navtrace "Navi-Log" "aus" 0 1 2
        choices phonetrace "Telefon-Log" "aus" 0 1

        if [ "$(variants | awk 'NR==1 { print $1 }')" -ge 31 ] 2>/dev/null; then
            case "$P" in 6.2|1.7) pw="" ;; *) pw=" (nur mit Protokoll 6.2/1.7)" ;; esac
            scr "AA 6.x$pw" "AA Einstellungen"
            hub_add "AA 6.x$pw"
            CPARENT="AA 6.x$pw"
            note "AA-6.x-Funktionen ab RC31, wirken nur mit Protokoll 6.2 oder 1.7. Log: aa6.log."
            # Aktion vor den Unterseiten: Eintraege nach choices landen sonst auf deren letzter Unterseite
            item "Log aa6 anzeigen ($(logname aa6 aa6.log))" "log aa6"
            choices touch "Touch abbrechen touch" "aus" 0 1 2
            choices touch_to "Touch-Waechter touch_to" "aus" 4000
            choices myou "Material You myou" "aus" 0 2 3
            choices guid48 "Navi-Ansagen 48 kHz guid48" "aus" 0 1
            choices bye "Akkustand + sauber trennen bye" "aus" 0 1
            [ "$(vnum $(card_variant))" -ge 32 ] 2>/dev/null && choices radio "Radio-Dienst radio (3/4 = v2 UKW+MW+Favoriten, radio.log)" "aus" 0 1 2 3 4
            [ "$(vnum $(card_variant))" -ge 33 ] 2>/dev/null && choices cmedia "Medien vom Auto anmelden und loggen cmedia (RC33, cmedia.log)" "aus" 0 1
            [ "$(vnum $(card_variant))" -ge 35 ] 2>/dev/null && choices huui "Design-Anfrage vom Handy huui (RC35, aa6.log)" "aus" 0 1 2
            [ "$(vnum $(card_variant))" -ge 36 ] 2>/dev/null && choices trace "Protokoll-Mitschnitt trace (RC36, aatrace.log)" "aus" 0 1
            if [ "$(vnum $(card_variant))" -ge 37 ] 2>/dev/null; then
                scr "AA 6.x Auto-Angaben (RC37)" "AA 6.x$pw"
                CPARENT="AA 6.x Auto-Angaben (RC37)"
                choices vr_media "Radio laeuft bei Sprachbedienung weiter vr_media" "aus" 0 1
                choices ping_to "Ping-Timeout fuers Handy ping_to" "nicht gesendet" 0 5000 8000 15000
                choices fuel "Kraftstoff fuel" "nicht gesendet" 0 1 3 7 8
                [ "$(vnum $(card_variant))" -ge 63 ] 2>/dev/null && choices sysaudio "Eigener Systemton-Kanal sysaudio (RC63, sysaudio.log)" "aus" 0 1
            fi
            if [ "$(vnum $(card_variant))" -ge 38 ] 2>/dev/null; then
                scr "AA 6.x GPS und Karte (RC38)" "AA 6.x$pw"
                CPARENT="AA 6.x GPS und Karte (RC38)"
                choices gps_rate "Auto-Position oefter senden gps_rate (pro Sekunde)" "wie das Radio liefert" 0 2 5 10
                choices gps_lead "Auto-Position vorausrechnen gps_lead (ms, gps.log)" "aus" 0 300 500 800 1200
                choices nav_back "Bei Rueckkehr zu AA die Karte holen nav_back" "aus" 0 1 2
                [ "$(vnum $(card_variant))" -ge 61 ] 2>/dev/null && choices vkeep "AA-Video im VW-Menue weiterlaufen vkeep (s, RC61)" "aus" 0 60 300 900
                choices phone_gps "Nur zum Vergleich: Auto-GPS nicht anbieten phone_gps" "aus" 0 1 2
                [ "$(vnum $(card_variant))" -ge 54 ] 2>/dev/null && choices vim "Video waehrend der Fahrt vim (RC54, vim.log)" "aus" 0 1 2 3
                [ "$(vnum $(card_variant))" -ge 63 ] 2>/dev/null && choices dr "Koppelnavigation dr (RC63, carsens.log D)" "aus" 0 1 2
            fi
            if [ "$(vnum $(card_variant))" -ge 39 ] 2>/dev/null; then
                scr "AA 6.x Zusatzmeldungen (RC39)" "AA 6.x$pw"
                CPARENT="AA 6.x Zusatzmeldungen (RC39)"
                choices compass "Kompass ans Handy compass (Kurs aus GPS)" "aus" 0 1
                choices call_avail "Telefonie verfuegbar melden call_avail" "aus" 0 1
                choices sdu "Dienst im Betrieb nachmelden sdu (Test)" "aus" 0 1
                choices ui_upd "Layout im Betrieb senden ui_upd (0x8009)" "aus" 0 1
                [ "$(vnum $(card_variant))" -ge 41 ] 2>/dev/null && choices car "Fahrzeugwerte ans Handy car (RC41, carsens.log)" "aus" 0 1
                [ "$(vnum $(card_variant))" -ge 42 ] 2>/dev/null && choices link "Handy-App ueber Dongle link (RC42, aalink.log)" "aus" 0 1
                [ "$(vnum $(card_variant))" -ge 42 ] 2>/dev/null && item "Log aalink anzeigen ($(logname link aalink.log))" "log aalink"
                [ "$(vnum $(card_variant))" -ge 45 ] 2>/dev/null && choices logbuf "Logs ueber RAM-Puffer logbuf (RC45, logio.log)" "aus" 0 1
                [ "$(vnum $(card_variant))" -ge 45 ] 2>/dev/null && choices cpu "Kern-Aufteilung cpu (RC45, cpupin.log)" "aus" 0 1 2
                [ "$(vnum $(card_variant))" -ge 47 ] 2>/dev/null && choices jitter "Ruckel-Messung jitter (RC47, jitter.log)" "aus" 0 1
                [ "$(vnum $(card_variant))" -ge 60 ] 2>/dev/null && choices tlat "Touch-Rundlauf tlat (RC60, tlat.log)" "aus" 0 1
                [ "$(vnum $(card_variant))" -ge 64 ] 2>/dev/null && choices plat "Ping-Laufzeit Radio-Handy plat (RC64, plat.log)" "aus" 0 1
                [ "$(vnum $(card_variant))" -ge 50 ] 2>/dev/null && choices pace "Ausgabepuffer gegen Ruckeln pace (ms, RC50)" "aus" 0 40 60 80 100
            fi
            # Layout als Unterseite, damit AA 6.x unter ca. 10 Eintraegen bleibt
            scr "AA 6.x Layout (ui)" "AA 6.x$pw"
            CPARENT="AA 6.x Layout (ui)"
            choices ui "Layout ans Handy ui" "aus" 0 1
            choices ui_theme "Theme ui_theme" "nicht gesendet" 0 1 2
            choices ui_t "Rand oben ui_t" "0" 0 20 40 60
            choices ui_hide "Statusleiste ausblenden ui_hide" "alles zeigen" 0 1 3 7
        fi
        CPARENT="AA Einstellungen"

        hub "AA Schalter" "AA-Mods"

        if [ -f $XBIN/btpers/btpers.sh ] || [ -f $XBIN/wlanign/wlanign.sh ] || [ -f $XBIN/btaudio/btaudio.sh ] || [ -f $XBIN/wlan/wlan.sh ]; then
            scr "AA Bluetooth / WLAN" "AA Schalter"
            [ -f $XBIN/wlan/wlan.sh ] && tog WLAN_DIREKT "WLAN-Direktverbindung zur App (aaappd 3, wlan.log, Neustart)"
            [ -f $XBIN/wlan/wlan.sh ] && tog WLAN_AUTO "WLAN automatisch mit App-Hotspot verbinden (aawlan, wlanap.log)"
            [ -f $XBIN/btpers/btpers.sh ] && item "Bluetooth-Kopplung jetzt sichern" "btflush"
            [ -f $XBIN/btpers/btpers.sh ] && tog BT_PERSIST "Bluetooth-Kopplung/WLAN-Netze sichern (PersShell, btpers.log)"
        fi
        if [ -f $XBIN/wlanign/wlanign.sh ]; then
            WS=$(wlanign_state)
            case "$WS" in
            on*) item "WLAN ohne Zuendung: AN   (waehlen = aus)" "wlanign off" ;;
            *)   item "WLAN ohne Zuendung: aus   (waehlen = an)" "wlanign on" ;;
            esac
            item "   WLAN ohne Zuendung: Zustand anzeigen ($WS)" "wlanign status"
        fi
        if [ -f $XBIN/btaudio/btaudio.sh ]; then
            item "Telefon Breitband: ab Werk an (Monitor, $(btwb_state))" "btwb status"
            item "   Telefon-Trace sichern (mods/log/btdts)" "btwb dts"
            item "   Breitband: Log anzeigen (btaudio.log)" "log btaudio"
        fi

        scr "AA Start-Schalter" "AA Schalter"
        tog HIDE_STATUS "OEM-Statusbilder ausblenden"
        tog AA_NO_RESTART "AA beim Start nicht neu starten"
        tog AA_FORCE_RESTART "AA beim Start immer neu starten"
        if [ -f $XBIN/hmi-ext/install-hmi-ext.sh ]; then
            if hmi_on; then
                HJI=$(ls -l /extbin/apps/hmi/HMI/jar/TestInterface-H29.319.115.jar 2>/dev/null | awk '{print $5; exit}')
                HJK=$(awk -F= '$1=="NEW_JAR" {print $2}' < $XBIN/hmi-ext/sizes.txt 2>/dev/null)
                if [ "$HJI" != "$HJK" ]; then tog INSTALL_HMI_EXT "HMI-Erweiterung aktualisieren (Radio ${HJI:-?} B, Karte ${HJK:-?} B)"
                else item "   HMI-Erweiterung aktuell (${HJI} B): Log anzeigen" "log hmi-ext"; fi
                tog UNINSTALL_HMI_EXT "HMI-Erweiterung entfernen (beim Start)"
            else tog INSTALL_HMI_EXT "HMI-Erweiterung installieren (beim Start)"; fi
        fi
        if [ -f $XBIN/starter/install-starter.sh ]; then
            if starter_on && grep -q "STARTER_VERSION=8" $BIN/AndroidAuto 2>/dev/null; then :
            else tog INSTALL_STARTER "Starter installieren/aktualisieren (beim Start)"; fi
        fi
        if [ -f $XBIN/reboot/reboot.sh ]; then
            tog AUTO_REBOOT "Nach HMI-Installation automatisch neu starten"
        fi

        scr "AA Diagnose" "AA Schalter"
        [ -x /extbin/apps/usr/bin/dumper ] && tog DUMPER "Core-Dumps (DUMPER)"
        tog WATCH "AA-Waechter (watch.log, alle 30 s)"
        [ -f $XBIN/diaglog/diag.sh ] && tog DIAG "Diagnose-Logger (mods/log, sloginfo/Prozesse, ab naechstem Start)"
        [ -f $XBIN/gst/gst.sh ] && tog GST_PROBE "GStreamer-Probe beim Start (gstprobe info + Latenz, gst.log)"
        [ -f $XBIN/chipid/chipid ] && item "Chip-ID jetzt auslesen (nur lesend, chipid.log)" "readhw chipid"

        if [ -f $XBIN/mcp/mcp.sh ]; then
            scr "AA Decoder (MCP)" "AA Schalter"
            tog MCP_FAST "Decoder schnell (mcpfast, DMA-Abfrage statt Sleep)"
            tog MCP_LOG "Decoder-Log (MCP-intern, mcplog.log)"
            item "mcp.log anzeigen (Laden der Firmware)" "log mcp"
            item "mcplog.log anzeigen (Decoder-Zeiten)" "log mcplog"
        fi

        if [ -f $M/bin/ssh/start-ssh.sh ]; then
            IP=$(wlan_ip)
            scr "AA Netzwerk / SSH" "AA Schalter"
            item "WLAN-Adresse anzeigen  (wlan0: ${IP:-keine})" "net"
            if ssh_up wlan; then
                item "SSH stoppen   (laeuft${IP:+: ssh root@$IP})" "ssh stop"
                item "SSH neu starten" "ssh start"
            else
                item "SSH jetzt starten   (laeuft nicht)" "ssh start"
            fi
            tog ENABLE_SSH "SSH automatisch beim Radiostart"
        fi

        hub "AA Module" "AA-Mods"
        if [ -f $M/$NAVCFG_REL ]; then
            NT=$(nav_get test); NT=${NT:-0}; ND=$(nav_get dir_cw); ND=${ND:-1}
            NE=$(nav_get dest); NE=${NE:-1}; NF=$(nav_get force_rg); NF=${NF:-1}; NB=$(nav_get bargraph); NB=${NB:-1}; NL=$(nav_get leave); NL=${NL:-1}; NR=$(nav_get resend); NR=${NR:-1}; NP=$(nav_get predict); NP=${NP:-1}; NG=$(nav_get rb_guess); NG=${NG:-0}
            scr "AA Kombi-Pfeile (HMI-Erweiterung)" "AA Module"
            item "Normalbetrieb (test=0)$(mark "$NT" 0)" "nav test 0"
            item "Pfeiltest: dreht alle 4 s um 45 Grad (test=1)$(mark "$NT" 1)" "nav test 1"
            item "Symboltest: alle Symbole nacheinander (test=2)$(mark "$NT" 2)" "nav test 2"
            item "Pfeilrichtung normal (dir_cw=1)$(mark "$ND" 1)" "nav dir_cw 1"
            item "Pfeilrichtung gespiegelt (dir_cw=0)$(mark "$ND" 0)" "nav dir_cw 0"
            item "Pfeile statt Kompass (force_rg=1)$(mark "$NF" 1)" "nav force_rg 1"
            item "VW-Zustand lassen, Kompass (force_rg=0)$(mark "$NF" 0)" "nav force_rg 0"
            item "Ziel-Entfernung + Restzeit an (dest=1)$(mark "$NE" 1)" "nav dest 1"
            item "Ziel-Entfernung + Restzeit aus (dest=0)$(mark "$NE" 0)" "nav dest 0"
            item "Annaeherungsbalken an (bargraph=1)$(mark "$NB" 1)" "nav bargraph 1"
            item "Annaeherungsbalken aus (bargraph=0)$(mark "$NB" 0)" "nav bargraph 0"
            scr "AA Kombi-Pfeile Anzeige" "AA Module"
            item "Pfeil alle 3 s nachsenden (resend=1)$(mark "$NR" 1)" "nav resend 1"
            item "Pfeil nur bei Aenderung senden (resend=0)$(mark "$NR" 0)" "nav resend 0"
            item "Entfernung mit GPS-Tempo mitzaehlen (predict=1)$(mark "$NP" 1)" "nav predict 1"
            item "Entfernung nur wie AA meldet (predict=0)$(mark "$NP" 0)" "nav predict 0"
            item "Kreisverkehr: Symbol + Ausfahrtnummer (rb_guess=0)$(mark "$NG" 0)" "nav rb_guess 0"
            item "Kreisverkehr: Richtung raten (rb_guess=1)$(mark "$NG" 1)" "nav rb_guess 1"
            item "Nach Zielende Navi-Seite verlassen (leave=1)$(mark "$NL" 1)" "nav leave 1"
            item "Navi-Seite nach Zielende stehen lassen (leave=0)$(mark "$NL" 0)" "nav leave 0"
        fi

        if [ -f $M/$CARCFG_REL ]; then
            CS=$(car_get show); CS=${CS:-0}; CT=$(car_get test); CT=${CT:-0}; CL=$(car_get log); CL=${CL:-1}; CP=$(car_get phone); CP=${CP:-0}
            scr "AA Kombi-Werte (MFA)" "AA Module"
            item "Werte aus, normaler Audiotext (show=0)$(mark "$CS" 0)" "car show 0"
            item "Werte immer auf der Audioseite (show=1)$(mark "$CS" 1)" "car show 1"
            item "Werte abwechselnd mit Audiotext (show=2)$(mark "$CS" 2)" "car show 2"
            item "Werteliste im Telefonmenue (phone=1)$(mark "$CP" 1)" "car phone 1"
            item "Telefonmenue normal, Favoriten (phone=0)$(mark "$CP" 0)" "car phone 0"
            item "Testbild aus (test=0)$(mark "$CT" 0)" "car test 0"
            item "Testbild Lineal: Zeichen/Zeilen zaehlen (test=1)$(mark "$CT" 1)" "car test 1"
            item "Testbild Umlaute/Gradzeichen (test=2)$(mark "$CT" 2)" "car test 2"
            item "Logger an (log=1)$(mark "$CL" 1)" "car log 1"
            item "Logger aus (log=0)$(mark "$CL" 0)" "car log 0"
            item "aacar.log anzeigen (letzte 60 Zeilen)" "log car"
            CR=$(car_get rvc); CR=${CR:-1}
            scr "AA Lenkwinkel (Rueckfahrlinien)" "AA Module"
            item "Lenkwinkel schnell, alle 40 ms (rvc=1)$(mark "$CR" 1)" "car rvc 1"
            item "Lenkwinkel aus (rvc=0)$(mark "$CR" 0)" "car rvc 0"
        fi

        if [ -f $M/$KEYCFG_REL ]; then
            KR=$(keys_get remap); KR=${KR:-0}; KL=$(keys_get log); KL=${KL:-1}; KG=$(keys_get long); KG=${KG:-1}
            scr "AA Tasten (Lenkrad/Radio)" "AA Module"
            if [ "$KR" = 1 ]; then item "Umbelegung (remap): AN   (waehlen = aus, alle Tasten wie VW)" "keys remap 0"
            else item "Umbelegung (remap): aus   (waehlen = an)" "keys remap 1"; fi
            if [ "$KG" = 1 ]; then item "Lang druecken = VW-Funktion: AN   (waehlen = aus)" "keys long 0"
            else item "Lang druecken = VW-Funktion: aus   (waehlen = an)" "keys long 1"; fi
            keys_rules > $MD/keys.rules 2>/dev/null
            while IFS='|' read RK RS RD; do
                [ -n "$RK" ] || continue
                if [ "$RS" = on ]; then item "$RK $RD: AN   (waehlen = aus)" "keys rule $RK off"
                else item "$RK $RD: aus   (waehlen = an)" "keys rule $RK on"; fi
            done < $MD/keys.rules
            if [ "$KL" = 1 ]; then item "Tasten-Logger: AN   (waehlen = aus)" "keys log 0"
            else item "Tasten-Logger: aus   (waehlen = an)" "keys log 1"; fi
            if [ -f $XSW/HMI_OFF_aakeys.Component ]; then
                item "aakeys ist AUS   (waehlen = an, ab Neustart)" "keys comp on"
            else
                item "aakeys komplett aus (ab Neustart)" "keys comp off"
            fi
            item "aakeys.log anzeigen (letzte 60 Zeilen)" "log keys"
        fi

        if [ -f $M/$TOUCHCFG_REL ]; then
            TL=$(touch_get log); TL=${TL:-1}; TA=$(touch_get abt); TA=${TA:-1}
            TD=$(touch_get drag_pct); TD=${TD:-50}; TM=$(touch_get mclick_pct); TM=${TM:-50}; TB=$(touch_get beep); TB=${TB:-1}
            scr "AA Touch (Latenz + ABT)" "AA Module"
            if [ "$TB" = 1 ]; then item "Klickton bei AA-Beruehrung: AN   (waehlen = aus)" "touch beep 0"
            else item "Klickton bei AA-Beruehrung: aus   (waehlen = an)" "touch beep 1"; fi
            if [ "$TA" = 1 ]; then item "ABT-Anpassung bei AA: AN   (waehlen = aus)" "touch abt 0"
            else item "ABT-Anpassung bei AA: aus   (waehlen = an)" "touch abt 1"; fi
            item "Drag-Schritt 50 %$(mark "$TD" 50)" "touch drag_pct 50"
            item "Drag-Schritt 25 %$(mark "$TD" 25)" "touch drag_pct 25"
            item "Drag-Schritt wie VW (100 %)$(mark "$TD" 100)" "touch drag_pct 100"
            item "Mehrfachklick-Zeit 50 %$(mark "$TM" 50)" "touch mclick_pct 50"
            item "Mehrfachklick-Zeit wie VW (100 %)$(mark "$TM" 100)" "touch mclick_pct 100"
            if [ "$TL" = 1 ]; then item "Einzelzeilen G/P: AN   (waehlen = aus)" "touch log 0"
            else item "Einzelzeilen G/P: aus   (waehlen = an)" "touch log 1"; fi
            item "Zusammenfassung (ABT-Werte, q, Drag/s)" "touch summary"
            if [ -f $XSW/HMI_OFF_aatouch.Component ]; then
                item "aatouch ist AUS   (waehlen = an, ab Neustart)" "touch comp on"
            else
                item "aatouch komplett aus (ab Neustart)" "touch comp off"
            fi
            [ -f $M/log/tlat.log ] && item "tlat.log anzeigen (RC60 Rundlauf)" "log tlat"
            [ -f $M/log/plat.log ] && item "plat.log anzeigen (RC64 Ping-Laufzeit)" "log plat"
        fi

        if [ -f $M/$SOUNDCFG_REL ]; then
            SS=$(sound_get set); SS=${SS:-1}; SO=$(sound_get on); SO=${SO:-1}; SL=$(sound_get log); SL=${SL:-1}
            scr "AA Sound (Sound-Menue in der App)" "AA Module"
            if [ "$SO" = 1 ]; then item "Sound-Seite der App: AN   (waehlen = aus)" "sound on 0"
            else item "Sound-Seite der App: aus   (waehlen = an)" "sound on 1"; fi
            if [ "$SS" = 1 ]; then item "Aendern aus der App: erlaubt   (waehlen = nur anzeigen)" "sound set 0"
            else item "Aendern aus der App: gesperrt   (waehlen = erlauben)" "sound set 1"; fi
            if [ "$SL" = 1 ]; then item "Log: AN   (waehlen = aus)" "sound log 0"
            else item "Log: aus   (waehlen = an)" "sound log 1"; fi
            if [ -f $XSW/HMI_OFF_aasound.Component ]; then
                item "aasound ist AUS   (waehlen = an, ab Neustart)" "sound comp on"
            else
                item "aasound komplett aus (ab Neustart)" "sound comp off"
            fi
        fi

        if [ -f $M/$NOTIFCFG_REL ]; then
            NO=$(notif_get on); NO=${NO:-1}; NP=$(notif_get popup); NP=${NP:-1}; NA=$(notif_get app); NA=${NA:-1}
            NS=$(notif_get popup_s); NS=${NS:-8}; NW=$(notif_get width); NW=${NW:-0}; NL=$(notif_get log); NL=${NL:-1}
            scr "AA Nachrichten (Handy-Benachrichtigungen, Playlist)" "AA Module"
            if [ "$NO" = 1 ]; then item "Nachrichten + Playlist: AN   (waehlen = aus)" "notif on 0"
            else item "Nachrichten + Playlist: aus   (waehlen = an)" "notif on 1"; fi
            if [ "$NP" = 1 ]; then item "Popup auf der Audio-Seite der MFA: AN   (waehlen = aus)" "notif popup 0"
            else item "Popup auf der Audio-Seite der MFA: aus   (waehlen = an)" "notif popup 1"; fi
            item "Popup-Dauer 4 s$(mark "$NS" 4)" "notif secs 4"
            item "Popup-Dauer 8 s$(mark "$NS" 8)" "notif secs 8"
            if [ "$NA" = 1 ]; then item "App-Name vor Absender: AN   (waehlen = aus)" "notif app 0"
            else item "App-Name vor Absender: aus   (waehlen = an)" "notif app 1"; fi
            item "Zeilenumbruch: keiner (Kombi schneidet ab)$(mark "$NW" 0)" "notif width 0"
            item "Zeilenumbruch nach 20 Zeichen$(mark "$NW" 20)" "notif width 20"
            item "Zeilenumbruch nach 24 Zeichen$(mark "$NW" 24)" "notif width 24"
            if [ "$NL" = 0 ]; then item "Log: aus   (waehlen = an, ohne Text)" "notif log 1"
            else item "Log: AN   (waehlen = aus)" "notif log 0"; fi
            if [ -f $XSW/HMI_OFF_aanotif.Component ]; then
                item "aanotif ist AUS   (waehlen = an, ab Neustart)" "notif comp on"
            else
                item "aanotif komplett aus (ab Neustart)" "notif comp off"
            fi
        fi

        if [ -f $M/$SETUPCFG_REL ]; then
            CS=$(setup_get set); CS=${CS:-1}; CO=$(setup_get on); CO=${CO:-1}; CL=$(setup_get log); CL=${CL:-1}
            scr "AA Fahrzeug-Einstellungen (VW-Fahrzeugmenue in AA)" "AA Module"
            if [ "$CO" = 1 ]; then item "AA-App Fahrzeug-Einstellungen: AN   (waehlen = aus)" "setup on 0"
            else item "AA-App Fahrzeug-Einstellungen: aus   (waehlen = an)" "setup on 1"; fi
            if [ "$CS" = 1 ]; then item "Aendern aus der App: erlaubt   (waehlen = nur anzeigen)" "setup set 0"
            else item "Aendern aus der App: gesperrt   (waehlen = erlauben)" "setup set 1"; fi
            if [ "$CL" = 1 ]; then item "Log: AN   (waehlen = aus)" "setup log 0"
            else item "Log: aus   (waehlen = an)" "setup log 1"; fi
            if [ -f $XSW/HMI_OFF_aasetup.Component ]; then
                item "aasetup ist AUS   (waehlen = an, ab Neustart)" "setup comp on"
            else
                item "aasetup komplett aus (ab Neustart)" "setup comp off"
            fi
        fi

        if [ -f $M/aaapp/aaapp.sh ]; then
            AR=$(awk -F= '/^rdk=/ { print $2; exit }' 2>/dev/null < $M/aaapp.cfg); AR=${AR:-1}
            AP=$(awk -F= '/^pan=/ { print $2; exit }' 2>/dev/null < $M/aaapp.cfg); AP=${AP:-0}
            scr "AA-Fahrzeug-App (Handy-App in AA)" "AA Module"
            hub_add "AA-Fahrzeug-App (Handy-App in AA)"
            if sw_on ENABLE_AAAPP; then item "Fahrzeug-App (ENABLE_AAAPP): AN   (waehlen = aus)" "app off"
            else item "Fahrzeug-App (ENABLE_AAAPP): aus   (waehlen = an)" "app on"; fi
            item "Status anzeigen (Bruecke, Bluetooth, WLAN, letzte Werte)" "app status"
            item "Verbindung Bluetooth (Handy-Tethering, pan=1)$(mark "$AP" 1)" "app pan 1"
            item "Verbindung nur WLAN (pan=0)$(mark "$AP" 0)" "app pan 0"
            item "Bluetooth-PAN jetzt verbinden" "app cmd pan_connect"
            item "Gekoppelte Telefone und Profile anzeigen" "app cmd bt_info"
            item "Reifendruck-SET aus der App erlaubt (rdk=1)$(mark "$AR" 1)" "app rdk 1"
            item "Reifendruck-SET aus der App gesperrt (rdk=0)$(mark "$AR" 0)" "app rdk 0"
            item "WLAN-Adresse anzeigen" "net"
        fi

        if [ -f $M/$CPCFG_REL ]; then
            cpc() {  # cpc <schluessel> <titel> <standard> <werte...>
                k=$1; t=$2; d=$3; shift 3; cur=$(cp_get $k)
                if [ -n "$CAT" ]; then
                    cat_flush; L=""
                    for v in "$@"; do L="$L${L:+;}$v=cp set $k $v"; done
                    echo "i|$(cclean "$t")|${cur:-Standard}|$L;Standard ($(cclean "$d"))=cp unset $k"
                    return 0
                fi
                scr "CarPlay $t: ${cur:-Standard}" "CarPlay Werte"
                for v in "$@"; do item "$k = $v$(mark "$cur" "$v")" "cp set $k $v"; done
                item "Standard des Radios ($d)$( [ -z "$cur" ] && echo '   <- aktiv')" "cp unset $k"
            }
            scr "CarPlay" "AA Module"
            hub_add "CarPlay"
            item "Status anzeigen  (geladen: $(cat $CPR/variant 2>/dev/null || echo OEM))" "cp status"
            item ">> CarPlay neu starten (Einstellungen anwenden, ohne iPhone)" "cp restart"
            item "   sofort neu starten (auch mit iPhone)" "cp restart force"
            if sw_on ENABLE_CP; then item "CarPlay-Mods (ENABLE_CP): AN   (waehlen = aus)" "cp enable off"
            else item "CarPlay-Mods (ENABLE_CP): aus   (waehlen = an)" "cp enable on"; fi
            if cp_starter_on; then item "CarPlay-Starter entfernen (beim Start)" "cp uninstall"
            else item "CarPlay-Starter installieren (beim Start, einmalig)" "cp install"; fi
            scr "CarPlay Werte" "CarPlay"
            cpc fps "FPS" "30" 30 60
            cpc video "CP1-Bildweg video" "aus" 0 1
            cpc vsync "VSync" "1" 0 1
            cpc buffers "Bildpuffer" "2" 2 3
            cpc copy "Bildkopie copy" "0" 0 3
            cpc prio "Bild-Thread-Prioritaet" "13" 13 15 21 25
            cpc rxprio "Audio-/Timing-Prioritaet rxprio" "aus" 0 1
            cpc profile "Profil-Log" "aus" 0 1
        fi

        if [ -f $XBIN/rvcdyn/rvcdyn.sh ]; then
            RE=$(ksh $XBIN/rvcdyn/rvcdyn.sh get enable 1); RS=$(ksh $XBIN/rvcdyn/rvcdyn.sh get sign 1)
            scr "Rueckfahrkamera Linien" "AA Module"
            item "Linien 90 s anzeigen: danach R einlegen, lenken" "rvc show 90"
            item "Dienst an (Standard, ab Start bereit)$(mark "$RE" 1)" "rvc set enable 1"
            item "Dienst aus$(mark "$RE" 0)" "rvc set enable 0"
            item "Lenkrichtung normal$(mark "$RS" 1)" "rvc set sign 1"
            item "Lenkrichtung gespiegelt$(mark "$RS" -1)" "rvc set sign -1"
            item "Linien sofort ausblenden" "rvc stop"
            item "Status und Log anzeigen" "rvc status"
                    fi

        if [ -f $XBIN/backup/backup.sh ]; then
            BS=$(awk 'NR==1 { gsub(/["%]/, ""); print substr($0, 1, 44) }' 2>/dev/null < $M/log/backup.status)
            scr "Backup: ${BS:-noch keins}" "AA Module"
            item "Backup starten (fs0 + /ffs, ca. 1-2 min, nicht wenn schon ein Dump liegt)" "backup start fs0"
            item "Liegt schon ein Dump auf der Karte?" "backup exists"
            item "Neuen Dump trotzdem anlegen" "backup start fs0 neu"
            item "Status / Fortschritt anzeigen" "backup status"
            item "Letztes Backup pruefen (alle Teile von der Karte zuruecklesen)" "backup verify"
            item "Backups auf der Karte auflisten" "backup list"
            item "Quellen, Groessen und freien Platz anzeigen" "backup check"
            item "backup.log anzeigen (letzte 60 Zeilen)" "log backup"
        fi

        scr "AA Logs" "AA-Mods"
        item "crash.log + Core-Dumps (ab RC22)" "log crash"
        item "boot.log (SD-Overlay)" "log boot"
        [ -f $M/log/$(logname aa6 aa6.log) ] && item "$(logname aa6 aa6.log) (AA 6.x, ab RC31)" "log aa6"
        [ -f $M/log/$(gps_logname) ] && item "$(gps_logname) (GPS-Position, ab RC28)" "log gps"
        [ -f $M/log/bt.log ] && item "bt.log (Bluetooth-Pairing und Kanaele, ab RC29)" "log bt"
        [ -f $M/log/radio.log ] && item "radio.log (AA-Radio-Dienst, ab RC32)" "log radio"
        [ -f $M/log/cmedia.log ] && item "cmedia.log (Medien vom Auto, ab RC33)" "log cmedia"
        [ -f $M/log/btpers.log ] && item "btpers.log (Bluetooth-Kopplung sichern)" "log btpers"
        item "menu.log (Aenderungen im Menue)" "log menu"
        scr "AA weitere Logs (Module)" "AA Logs"
        [ -f $M/log/hmi-ext.log ] && item "hmi-ext.log (HMI-Erweiterung)" "log hmi"
        [ -f $M/log/aacar.log ] && item "aacar.log (Fahrzeugwerte)" "log car"
        [ -f $M/log/aakeys.log ] && item "aakeys.log (Tasten)" "log keys"
        [ -f $M/log/wlan.log ] && item "wlan.log (WLAN-Direktverbindung)" "log wlan"
        [ -f $XBIN/wlan/wlan.sh ] && item "aaappd.log (WLAN-Direkt, RAM)" "log app"
        [ -f $M/log/cp-profile.log ] && item "cp-profile.log (CarPlay)" "log cp"
        [ -f $M/log/cp-starter.log ] && item "cp-starter.log (CarPlay-Starter)" "log cpstart"
        [ -f $M/log/backup.log ] && item "backup.log (Full-Backup)" "log backup"
        [ -f $M/log/chipid.log ] && item "chipid.log (Die-ID, ID_CODE, GP/HS)" "log chipid"
    fi
    if [ -n "$CAT" ]; then cat_flush; return 0; fi
    mv -f $E $ESD
}

# ---------- Hauptteil ----------
cmd=${1:-status}; [ $# -gt 0 ] && shift
# ---------- Hardware jetzt auslesen (nur manuell aus dem GEM, nie beim Start) ----------
# chipid: Die-ID/ID_CODE/CTRL_CORE_STATUS. Laeuft im Hintergrund, damit
# das GEM nicht haengt, falls ein Registerzugriff nicht zurueckkommt.
do_readhw() {
    case "$1" in
    chipid) B=$XBIN/chipid/chipid;   L=$M/log/chipid.log ;;
    *) echo "readhw chipid"; return 2 ;;
    esac
    [ -f $B ] || { say "FEHLER: $B fehlt auf der Karte"; return 1; }
    mkdir -p $RUN 2>/dev/null; X=$RUN/hw_$1; D=$RUN/hw_$1.done
    cp -f $B $X 2>/dev/null && chmod 755 $X 2>/dev/null || { say "FEHLER: Kopie nach $RUN fehlgeschlagen"; return 1; }
    rm -f $D
    log "readhw $1: manuell aus dem GEM gestartet"
    (
        echo "----- $(date '+%Y-%m-%d %H:%M:%S' 2>/dev/null) manuell (GEM) -----"
        $X 2>&1; echo "(chipid rc=$?)"
        : > $D
    ) </dev/null >> $L 2>&1 &
    n=0; while [ $n -lt 15 ] && [ ! -f $D ]; do sleep 1; n=$((n+1)); done
    if [ -f $D ]; then
        say "$1: fertig nach ${n}s. Ergebnis (auch in mods/log/${L##*/}):"
        awk '/^----- / { b = "" } { b = b $0 "\n" } END { printf "%s", b }' $L
    else
        say "$1: nach 15 s noch nicht fertig, laeuft im Hintergrund weiter. Ergebnis spaeter in mods/log/${L##*/}."
    fi
    return 0
}

case "$cmd" in
status)   do_status ;;
variant)  do_variant "$1"; rc=$?; [ $rc = 0 ] && echo "Wirksam nach '>> Aenderungen anwenden' oder beim naechsten Radiostart." ;;
set)      do_set "$1" "$2"; rc=$? ;;
unset)    do_unset "$1"; rc=$? ;;
ident)    do_ident "$1"; rc=$? ;;
proto)    do_proto "$1"; rc=$? ;;
defaults) do_defaults; rc=$? ;;
kbd)      do_kbd "$1"; rc=$? ;;
restart)  do_restart "$1"; rc=$? ;;
switch)   do_switch "$1" "$2"; rc=$? ;;
log)      do_log "$1"; exit $? ;;
readhw)   need_card; do_readhw "$1"; exit $? ;;
btflush)  need_card; [ -f $XBIN/btpers/btpers.sh ] || { say "FEHLER: mods/bin/btpers fehlt"; exit 1; }; say "Bluetooth-Kopplung/WLAN-Netze werden gesichert (PersShell -f) ..."; ksh $XBIN/btpers/btpers.sh flush </dev/null 2>&1 | awk 'NR <= 8'; say "Fertig, Details in mods/log/btpers.log."; exit 0 ;;
net)      do_net; exit $? ;;
ssh)      do_ssh "$1"; rc=$? ;;
nav)      do_nav "$1" "$2"; rc=$? ;;
wlanign)  do_wlanign "$1"; rc=$? ;;
btwb)     do_btwb "$1"; rc=$? ;;
car)      do_car "$1" "$2"; rc=$? ;;
keys)     do_keys "$1" "$2" "$3"; rc=$? ;;
touch)    do_touch "$1" "$2"; rc=$? ;;
sound)    do_sound "$1" "$2"; rc=$? ;;
notif)    do_notif "$1" "$2"; rc=$? ;;
setup)    do_setup "$1" "$2"; rc=$? ;;
cp)       do_cp "$1" "$2" "$3"; rc=$? ;;
app)      do_app "$1" "$2"; rc=$? ;;
rvc)      [ -n "$SD" ] && [ -f $XBIN/rvcdyn/rvcdyn.sh ] || { echo "FEHLER: mods/bin/rvcdyn fehlt auf der Karte"; exit 1; }
          log "Rueckfahrkamera-Linien: $*"
          ksh $XBIN/rvcdyn/rvcdyn.sh "$1" "$2" "$3"; rc=$? ;;
backup)   need_card
          [ -f $XBIN/backup/backup.sh ] || { echo "FEHLER: mods/bin/backup fehlt auf der Karte"; exit 1; }
          case "$1" in start|status|verify|list|check|exists) ;; *) echo "backup start fs0 [neu] | status | verify | list | check | exists"; exit 2 ;; esac
          [ "$1" = start ] && log "Backup angefordert: $2"
          ksh $XBIN/backup/backup.sh "$1" "$2" "$3"; rc=$? ;;
reboot)   need_card
          [ -f $XBIN/reboot/reboot.sh ] || { echo "FEHLER: mods/bin/reboot/reboot.sh fehlt auf der Karte"; exit 1; }
          log "Neustart aus dem GEM-Menue angefordert"
          echo "Radio startet in wenigen Sekunden neu (Log mods/log/reboot.log)."
          ( sleep 3; ksh $XBIN/reboot/reboot.sh gem-menu ) </dev/null >/dev/null 2>&1 &
          exit 0 ;;
gen)      do_gen; exit $? ;;
catalog)  CAT=1; do_gen; exit $? ;;
*)        echo "Unbekannt: $cmd"; exit 2 ;;
esac
rc=${rc:-0}
case "$cmd" in variant|set|unset|ident|proto|defaults|kbd) [ $rc = 0 ] && pending ;; esac
case "$cmd" in set|unset|ident|proto|defaults|kbd)
    [ $rc = 0 ] && echo "Wirksam nach '>> Aenderungen anwenden' (AA-Neustart) oder beim naechsten Radiostart." ;;
esac
do_gen >/dev/null 2>&1
[ "$cmd" = status ] || echo "(Menue-Beschriftungen aktualisieren sich beim naechsten Oeffnen des GEM)"
exit $rc
