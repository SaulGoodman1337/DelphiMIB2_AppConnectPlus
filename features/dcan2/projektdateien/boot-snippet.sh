# ============================================================================
# OBSOLET / NICHT EINBAUEN (Sicherheits-Korrektur 01.12.2026)
# Ein physischer Register-Zugriff im Boot-Pfad (CHIPID) hat das Radio komplett
# aufgehaengt (AA tot, nur ohne SD lauffaehig). dcan2read darf NICHT automatisch
# beim Boot laufen. Nur von Hand aus einer Shell nach dem Boot ausfuehren.
# Dieser Block bleibt nur als Doku stehen - NICHT in boot.sh uebernehmen.
# ============================================================================
# ---------- DCAN2-Lesen (mods/DCAN2) ----------
# Spiegelt exakt die CHIPID-Konvention: Binary wird NICHT von SD ausgefuehrt,
# sondern nach $RUN (RAM) kopiert, chmod 755, gestartet. Ausgabe an
# mods/log/dcan.log. NUR LESEND - dcan2read schreibt kein DCAN-Register.
# Einfuegen in boot.sh analog zum CHIPID-Block.
if [ -f $M/DCAN2 ]; then
    if [ -f $M/dcan2/dcan2read ] && mkdir -p $RUN 2>/dev/null \
       && cp -f $M/dcan2/dcan2read $RUN/dcan2read 2>/dev/null \
       && chmod 755 $RUN/dcan2read 2>/dev/null; then
        log "DCAN2: lese DCAN2 nur-lesend (MSGVAL/Aktivitaet) -> mods/log/dcan.log"
        {
            echo "----- $(date 2>/dev/null) -----"
            $RUN/dcan2read 8 250
        } >> $M/log/dcan.log 2>&1
        log "DCAN2: rc=$?, Ausgabe in mods/log/dcan.log"
    else
        log "DCAN2: FEHLER mods/dcan2/dcan2read fehlt oder nicht nach $RUN kopiert"
    fi
fi
