# ---------- AA-Fahrzeug-App (mods/ENABLE_AAAPP) ----------
# Kopfkommentar boot.sh:
#   ENABLE_AAAPP      AA-Fahrzeug-App: WLAN-Bruecke aaappd (Port 7313) + hmi-ext aaapp (mods/aaapp/, mods/aaapp.cfg)
if [ -f $M/ENABLE_AAAPP ]; then
    if [ -f $M/aaapp/aaapp.sh ]; then
        ksh $M/aaapp/aaapp.sh --boot </dev/null >>$M/log/aaapp.log 2>&1 &
        log "AA-Fahrzeug-App: WLAN-Bruecke startet, sobald der WLAN-Stack da ist (mods/log/aaapp.log)"
    else
        log "AA-Fahrzeug-App: FEHLER mods/aaapp/aaapp.sh fehlt"
        RC=1
    fi
fi
