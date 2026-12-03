# rvcdyn (Rueckfahrkamera dynamische Linien), in mods/boot.sh nach dem Start der HMI-Erweiterung:
[ -f $XBIN/rvcdyn/rvcdyn.sh ] && ksh $XBIN/rvcdyn/rvcdyn.sh start >> $M/log/boot.log 2>&1
