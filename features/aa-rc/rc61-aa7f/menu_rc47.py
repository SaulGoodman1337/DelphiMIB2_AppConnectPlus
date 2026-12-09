"""Apply the RC47 key (jitter) to an AA-Mods menu.sh that already has the RC45 entries (menu_rc45.py)."""
import sys
p = sys.argv[1]
s = open(p, newline='').read()
if '|jitter)' in s or 'choices jitter ' in s:
    sys.exit('already patched')
def rep(a, b):
    global s
    assert s.count(a) == 1, (a, s.count(a))
    s = s.replace(a, b)
nl = '\r\n' if '\r\n' in s else '\n'
rep('logbuf|cpu) echo 45 ;;', 'logbuf|cpu) echo 45 ;; jitter) echo 47 ;;')
rep('logbuf=[01]|cpu=[012]|', 'logbuf=[01]|cpu=[012]|jitter=[01]|')
rep('car|link|logbuf|cpu|profile', 'car|link|logbuf|cpu|jitter|profile')
rep('link=0|logbuf=0|cpu=0) echo " aus" ;;', 'link=0|logbuf=0|cpu=0|jitter=0) echo " aus" ;; jitter=1) echo " an" ;;')
a = '                [ "$(vnum $(card_variant))" -ge 45 ] 2>/dev/null && choices cpu "Kern-Aufteilung cpu (RC45, cpupin.log)" "aus" 0 1 2' + nl
rep(a, a + '                [ "$(vnum $(card_variant))" -ge 47 ] 2>/dev/null && choices jitter "Ruckel-Messung jitter (RC47, jitter.log)" "aus" 0 1' + nl)
open(p, 'w', newline='').write(s)
print('ok')
