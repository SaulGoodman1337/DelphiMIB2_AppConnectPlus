"""Apply the RC45 keys (logbuf, cpu) to an AA-Mods menu.sh that already has the RC42 entry (menu_rc42.py)."""
import sys
p = sys.argv[1]
s = open(p, newline='').read()
if '|logbuf)' in s or 'choices logbuf ' in s:
    sys.exit('already patched')
def rep(a, b):
    global s
    assert s.count(a) == 1, (a, s.count(a))
    s = s.replace(a, b)
nl = '\r\n' if '\r\n' in s else '\n'
rep('link) echo 42 ;;', 'link) echo 42 ;; logbuf|cpu) echo 45 ;;')
rep('ui_upd=[01]|car=[01]|link=[01]|', 'ui_upd=[01]|car=[01]|link=[01]|logbuf=[01]|cpu=[012]|')
rep('compass|call_avail|sdu|ui_upd|car|link|profile', 'compass|call_avail|sdu|ui_upd|car|link|logbuf|cpu|profile')
rep('ui_upd=0|car=0|link=0) echo " aus" ;; compass=1|call_avail=1|sdu=1|ui_upd=1|car=1|link=1) echo " an" ;;',
    'ui_upd=0|car=0|link=0|logbuf=0|cpu=0) echo " aus" ;; compass=1|call_avail=1|sdu=1|ui_upd=1|car=1|link=1|logbuf=1) echo " an" ;; cpu=1) echo " AA Kern 2, HMI Kern 1" ;; cpu=2) echo " AA Kern 1, HMI Kern 2" ;;')
a = '                [ "$(vnum $(card_variant))" -ge 42 ] 2>/dev/null && choices link "Handy-App ueber Dongle link (RC42, aalink.log)" "aus" 0 1' + nl
rep(a, a + '                [ "$(vnum $(card_variant))" -ge 45 ] 2>/dev/null && choices logbuf "Logs ueber RAM-Puffer logbuf (RC45, logio.log)" "aus" 0 1' + nl
       + '                [ "$(vnum $(card_variant))" -ge 45 ] 2>/dev/null && choices cpu "Kern-Aufteilung cpu (RC45, cpupin.log)" "aus" 0 1 2' + nl)
open(p, 'w', newline='').write(s)
print('ok')
