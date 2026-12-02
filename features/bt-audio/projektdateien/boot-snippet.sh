# ---------- Bluetooth-Telefonie Breitband (mods/btaudio, Schalter mods/BT_WIDEBAND) ----------
# Frueh starten: der Hook muss am PhoneServer haengen, bevor Bluetooth startet (PWR_StartBt).
# Ohne Schalter laeuft nur der Monitor (nur lesend, WBS-Status jedes Telefonats -> mods/log/btaudio.log).
if [ -f $M/btaudio/btaudio.sh ]; then
    ksh $M/btaudio/btaudio.sh --boot </dev/null >/dev/null 2>&1 &
    if [ -f $M/BT_WIDEBAND ]; then
        log "BT_WIDEBAND: Breitband-Telefonie (WBS/mSBC) wird beim BT-Start gesetzt (mods/log/btaudio.log)"
    else
        log "BT_WIDEBAND: aus, nur WBS-Monitor (mods/log/btaudio.log)"
    fi
fi

