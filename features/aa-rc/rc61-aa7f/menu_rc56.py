"""Apply the RC56 key (guidduck: nav prompt ducks instead of pausing the phone media) to an AA-Mods
menu.sh that already has the RC55 entry (menu_rc55.py). Page "AA Audio und Logger" gets
"Navi-Ansage: Musik leiser statt Pause guidduck" (8 entries, limit 10)."""
import sys
p = sys.argv[1]
s = open(p, newline='').read()
if 'guidduck' in s:
    sys.exit('already patched')
def rep(a, b):
    global s
    assert s.count(a) == 1, (a, s.count(a))
    s = s.replace(a, b)
nl = '\r\n' if '\r\n' in s else '\n'
rep('par) echo 55 ;;', 'par) echo 55 ;; guidduck) echo 56 ;;')
rep('|vim=[0123]|', '|vim=[0123]|guidduck=[01]|')
rep('jitter|pace|vim|par|profile', 'jitter|pace|vim|par|guidduck|profile')
rep('pace=0|vim=0) echo " aus" ;;', 'pace=0|vim=0|guidduck=0) echo " aus" ;; guidduck=1) echo " an: Musik bei Ansage leiser statt Pause (ab RC56)" ;;')
rep('        choices afocus "Audiofokus afocus" "aus" 0 1 2 3' + nl,
    '        choices afocus "Audiofokus afocus" "aus" 0 1 2 3' + nl +
    '        [ "$(vnum $(card_variant))" -ge 56 ] 2>/dev/null && choices guidduck "Navi-Ansage: Musik leiser statt Pause guidduck (RC56)" "aus" 0 1' + nl)
open(p, 'w', newline='').write(s)
print('ok')
