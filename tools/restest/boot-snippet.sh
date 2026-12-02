# ---------- Display-Aufloesungstest (optional, mods/RES_TEST = "<modus> [haltezeit]") ----------
if [ -f $M/RES_TEST ] && [ -f $M/restest/restest.sh ]; then
    RT=$(awk 'NR==1 {print $1, $2}' $M/RES_TEST 2>/dev/null)
    set -- $RT
    RT_MODE=${1:-1}; RT_HOLD=${2:-30}
    log "RESTEST: Modus $RT_MODE, Haltezeit ${RT_HOLD}s, Start in 90 s (Log mods/log/restest.log)"
    ( sleep 90; ksh $M/restest/restest.sh $RT_MODE $RT_HOLD ) </dev/null >/dev/null 2>&1 &
fi
