#!/bin/sh
# AA-Mods-Menue im GEM einrichten: je ein Link
#   /extbin/apps/GEM/zz_AA-Mods.esd      -> /ramdisk/sdmods/menu/zz_AA-Mods.esd
#   /extbin/apps/GEM_PROD/zz_AA-Mods.esd -> /ramdisk/sdmods/menu/zz_AA-Mods.esd
# runHMI.sh waehlt beim HMI-Start GEM_PROD, wenn /tmp/production existiert, sonst GEM.
# Am Radio (30.11.2026) zeigt das GEM die reduzierte Hauptseite aus GEM_PROD
# ("MIB_STD2_VW_ESD_reduced_V07"), obwohl boot.sh kein /tmp/production sah.
# Deshalb kommt der Link in BEIDE Ordner.
# Die Menueseite selbst erzeugt boot.sh bei jedem Start im RAM (menu.sh gen).
# Ohne Karte zeigt der Link ins Leere: GEM zeigt dann einfach keine AA-Mods-Seite
# ("zz_" wird als letzte Datei gelesen, die OEM-Seiten bleiben unberuehrt).
# AP-Schutz: die geschuetzten GEM-Dateien sind nur OnlineCoreServices.esd und
# OnlineServices.esd (in GEM); beide bleiben unveraendert. Sonst wird nichts angefasst.
#   ksh <karte>/mods/bin/menu/install-menu.sh        einrichten (fehlende Links ergaenzen)
#   ksh <karte>/mods/bin/menu/install-menu.sh check  nur pruefen
# Exitcodes: 0 mindestens ein Link neu, 2 alles schon eingerichtet, 1 Fehler
T=/ramdisk/sdmods/menu/zz_AA-Mods.esd
echo "[menu] Pruefe ($(date 2>/dev/null)), developer=$([ -f /tmp/developer ] && echo ja || echo nein) production=$([ -f /tmp/production ] && echo ja || echo nein)"
[ "$SYSTEM_RUNMODE" = swdl ] && { echo "[menu] SWDL-Modus, Abbruch"; exit 1; }
NEW=0; OK=0; ERR=0
for GEM in /extbin/apps/GEM /extbin/apps/GEM_PROD; do
    L=$GEM/zz_AA-Mods.esd
    if [ ! -d $GEM ]; then echo "[menu] $GEM fehlt, uebersprungen"; continue; fi
    if [ ! -f $GEM/VW_Main.esd ] && [ ! -f $GEM/VW_Main_red_V07.esd ]; then
        echo "[menu] FEHLT Hauptseite in $GEM (andere Firmware?), uebersprungen"; ERR=1; continue
    fi
    if [ -L $L ]; then echo "[menu] schon da: $(ls -l $L 2>&1)"; OK=1; continue; fi
    [ -e $L ] && { echo "[menu] FEHLER $L ist eine normale Datei, nicht angefasst"; ERR=1; continue; }
    [ "$1" = check ] && { echo "[menu] fehlt noch: $L"; continue; }
    if ln -s $T $L 2>/dev/null && [ -L $L ]; then
        echo "[menu] OK angelegt: $(ls -l $L 2>&1)"; NEW=1
    else
        rm -f $L 2>/dev/null
        echo "[menu] FEHLER: Link $L nicht anlegbar"; ERR=1
    fi
done
sync 2>/dev/null
[ "$1" = check ] && exit 0
[ $NEW = 1 ] && { echo "[menu] GEM oeffnen (Taste MENU ca. 10 s halten) -> Green Engineering Menu -> AA-Mods"; exit 0; }
[ $OK = 1 ] && [ $ERR = 0 ] && exit 2
[ $OK = 1 ] && exit 2
exit 1
