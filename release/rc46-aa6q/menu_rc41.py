"""Apply the RC41 key (car) to an AA-Mods menu.sh that already has the RC39 page (menu_rc39.py)."""
import sys
p = sys.argv[1]
s = open(p, newline='').read()
if '|car)' in s or 'choices car ' in s:
    sys.exit('already patched')
def rep(a, b):
    global s
    assert s.count(a) == 1, (a, s.count(a))
    s = s.replace(a, b)
nl = '\r\n' if '\r\n' in s else '\n'
rep('compass|call_avail|sdu|ui_upd) echo 39 ;;', 'compass|call_avail|sdu|ui_upd) echo 39 ;; car) echo 41 ;;')
rep('compass=[01]|call_avail=[01]|sdu=[01]|ui_upd=[01]|', 'compass=[01]|call_avail=[01]|sdu=[01]|ui_upd=[01]|car=[01]|')
rep('compass|call_avail|sdu|ui_upd|profile', 'compass|call_avail|sdu|ui_upd|car|profile')
rep('compass=0|call_avail=0|sdu=0|ui_upd=0) echo " aus" ;; compass=1|call_avail=1|sdu=1|ui_upd=1) echo " an" ;;', 'compass=0|call_avail=0|sdu=0|ui_upd=0|car=0) echo " aus" ;; compass=1|call_avail=1|sdu=1|ui_upd=1|car=1) echo " an" ;;')
a = '                choices ui_upd "Layout im Betrieb senden ui_upd (0x8009)" "aus" 0 1' + nl
rep(a, a + '                [ "$(vnum $(card_variant))" -ge 41 ] 2>/dev/null && choices car "Fahrzeugwerte ans Handy car (RC41, carsens.log)" "aus" 0 1' + nl)
open(p, 'w', newline='').write(s)
print('ok')
