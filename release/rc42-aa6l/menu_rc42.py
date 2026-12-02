"""Apply the RC42 key (link) to an AA-Mods menu.sh that already has the RC41 entry (menu_rc41.py)."""
import sys
p = sys.argv[1]
s = open(p, newline='').read()
if '|link)' in s or 'choices link ' in s:
    sys.exit('already patched')
def rep(a, b):
    global s
    assert s.count(a) == 1, (a, s.count(a))
    s = s.replace(a, b)
nl = '\r\n' if '\r\n' in s else '\n'
rep('car) echo 41 ;;', 'car) echo 41 ;; link) echo 42 ;;')
rep('ui_upd=[01]|car=[01]|', 'ui_upd=[01]|car=[01]|link=[01]|')
rep('compass|call_avail|sdu|ui_upd|car|profile', 'compass|call_avail|sdu|ui_upd|car|link|profile')
rep('ui_upd=0|car=0) echo " aus" ;; compass=1|call_avail=1|sdu=1|ui_upd=1|car=1) echo " an" ;;', 'ui_upd=0|car=0|link=0) echo " aus" ;; compass=1|call_avail=1|sdu=1|ui_upd=1|car=1|link=1) echo " an" ;;')
a = '                [ "$(vnum $(card_variant))" -ge 41 ] 2>/dev/null && choices car "Fahrzeugwerte ans Handy car (RC41, carsens.log)" "aus" 0 1' + nl
rep(a, a + '                [ "$(vnum $(card_variant))" -ge 42 ] 2>/dev/null && choices link "Handy-App ueber Dongle link (RC42, aalink.log)" "aus" 0 1' + nl)
open(p, 'w', newline='').write(s)
print('ok')
