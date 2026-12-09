"""Apply the RC50 key (pace) to an AA-Mods menu.sh that already has the RC47 entry (menu_rc47.py)."""
import sys
p = sys.argv[1]
s = open(p, newline='').read()
if '|pace)' in s or 'choices pace ' in s:
    sys.exit('already patched')
def rep(a, b):
    global s
    assert s.count(a) == 1, (a, s.count(a))
    s = s.replace(a, b)
nl = '\r\n' if '\r\n' in s else '\n'
rep('jitter) echo 47 ;;', 'jitter) echo 47 ;; pace) echo 50 ;;')
rep('jitter=[01]|', 'jitter=[01]|pace=0|pace=[2-9][0-9]|pace=1[0-4][0-9]|pace=150|')
rep('car|link|logbuf|cpu|jitter|profile', 'car|link|logbuf|cpu|jitter|pace|profile')
rep('cpu=0|jitter=0) echo " aus" ;;', 'cpu=0|jitter=0|pace=0) echo " aus" ;; pace=*) echo " ${1#pace=} ms spaeter, gleichmaessiger" ;;')
a = '                [ "$(vnum $(card_variant))" -ge 47 ] 2>/dev/null && choices jitter "Ruckel-Messung jitter (RC47, jitter.log)" "aus" 0 1' + nl
rep(a, a + '                [ "$(vnum $(card_variant))" -ge 50 ] 2>/dev/null && choices pace "Ausgabepuffer gegen Ruckeln pace (ms, RC50)" "aus" 0 40 60 80 100' + nl)
open(p, 'w', newline='').write(s)
print('ok')
