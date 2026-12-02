# ---------- vbench: Software-Decoder-Benchmark (optional, Schalter mods/RUN_VBENCH) ----------
# Einmaliger Lauf 90 s nach dem Start, Log mods/log/vbench.log. Der Schalter
# wird vom Skript selbst geloescht.
if [ -f $M/RUN_VBENCH ] && [ -f $M/vbench/vbench.sh ]; then
    log "VBENCH: Start in 90 s (Log mods/log/vbench.log, Dauer etwa 5 Minuten)"
    ( sleep 90; ksh $M/vbench/vbench.sh ) </dev/null >/dev/null 2>&1 &
fi
