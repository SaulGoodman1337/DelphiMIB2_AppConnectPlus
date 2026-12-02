# ---------- WLAN ohne Zuendung (mods/WLAN_NO_IGNITION) ----------
# Patcht PhoneServer nur im RAM (siehe mods/wlanign/), sobald er laeuft.
if [ -f $M/WLAN_NO_IGNITION ]; then
    if [ -f $M/wlanign/wlanign.sh ]; then
        ksh $M/wlanign/wlanign.sh --boot >>$M/log/wlanign.log 2>&1 &
        log "WLAN ohne Zuendung: wird gesetzt, sobald PhoneServer laeuft (mods/log/wlanign.log)"
    else
        log "WLAN ohne Zuendung: FEHLER $M/wlanign/wlanign.sh fehlt"
        RC=1
    fi
else
    log "WLAN ohne Zuendung: aus (mods/WLAN_NO_IGNITION fehlt)"
fi
