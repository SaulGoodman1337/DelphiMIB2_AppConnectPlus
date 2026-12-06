"""Apply the RC54 key (vim, video in motion) to an AA-Mods menu.sh that already has the RC50 entry (menu_rc50.py). Entry goes to the page "AA 6.x GPS und Karte (RC38)" (page RC39 already has 10 entries)."""
import sys
p = sys.argv[1]
s = open(p, newline='').read()
if '|vim)' in s or 'choices vim ' in s:
    sys.exit('already patched')
def rep(a, b):
    global s
    assert s.count(a) == 1, (a, s.count(a))
    s = s.replace(a, b)
nl = '\r\n' if '\r\n' in s else '\n'
rep('pace) echo 50 ;;', 'pace) echo 50 ;; vim) echo 54 ;;')
rep('|pace=150|', '|pace=150|vim=[0123]|')
rep('jitter|pace|profile', 'jitter|pace|vim|profile')
rep('pace=0) echo " aus" ;;', 'pace=0|vim=0) echo " aus" ;; vim=1) echo " Fahrstatus, Gang P, Handbremse" ;; vim=2) echo " + Tempo und Gyro 0 (Standard)" ;; vim=3) echo " + GPS-Tempo/Kurs 0 (wie aa-proxy)" ;;')
a = '                choices phone_gps "Nur zum Vergleich: Auto-GPS nicht anbieten phone_gps" "aus" 0 1 2' + nl
rep(a, a + '                [ "$(vnum $(card_variant))" -ge 54 ] 2>/dev/null && choices vim "Video waehrend der Fahrt vim (RC54, vim.log)" "aus" 0 1 2 3' + nl)
open(p, 'w', newline='').write(s)
print('ok')
