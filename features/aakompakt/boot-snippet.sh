# ---------- Kompaktanzeige ueber der AA-Wetterkachel (aakompakt, nativer Dienst, mods/bin/aakompakt) ----------
# Startet nur, wenn mods/config/aakompakt.cfg enable=1; aakompakt.sh start kehrt sofort zurueck.
# Schreibt nur /ramdisk/aakompakt und mods/log/aakompakt.log. Sichtbar nur bei aa_vis=1 (AndroidAuto ab RC48).
[ -f $XBIN/aakompakt/aakompakt.sh ] && ksh $XBIN/aakompakt/aakompakt.sh start </dev/null >> $M/log/boot.log 2>&1
