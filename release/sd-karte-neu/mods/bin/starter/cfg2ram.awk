# aa.cfg -> RAM-Kopie fuer AndroidAuto (aufgerufen von Starter und boot.sh):
#   awk -v sd=<Kartenwurzel> -f cfg2ram.awk mods/aa/aa.cfg > /ramdisk/sdmods/aa.cfg
# Entfernt Kommentare, Leerzeilen und Windows-Zeilenenden (AA liest nur ca. 1,7 KB).
# *_log ohne fuehrenden "/" = Dateiname in <Karte>/mods/log; fehlende Logpfade werden ergaenzt.
{ sub(/\r$/, "") }
/^[ \t]*#/ || /^[ \t]*$/ { next }
{
    i = index($0, "="); if (i < 2) next
    k = substr($0, 1, i - 1); v = substr($0, i + 1)
    gsub(/[ \t]/, "", k); sub(/^[ \t]+/, "", v); sub(/[ \t]+$/, "", v)
    if (k ~ /_log$/ && v != "" && substr(v, 1, 1) != "/") v = sd "/mods/log/" v
    seen[k] = 1; print k "=" v
}
END {
    if (!seen["profile_log"])    print "profile_log=" sd "/mods/log/profile.log"
    if (!seen["navtrace_log"])   print "navtrace_log=" sd "/mods/log/nav.log"
    if (!seen["phonetrace_log"]) print "phonetrace_log=" sd "/mods/log/phone.log"
    if (!seen["gps_log"])        print "gps_log=" sd "/mods/log/gps.log"
}
