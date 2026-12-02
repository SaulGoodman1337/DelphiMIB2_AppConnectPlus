"""Apply the RC39 keys (compass, call_avail, sdu, ui_upd) to an AA-Mods menu.sh that already has the RC38 page (menu_rc38.py)."""
import sys
p = sys.argv[1]
s = open(p, newline='').read()
if 'call_avail' in s:
    sys.exit('already patched')
def rep(a, b):
    global s
    assert s.count(a) == 1, (a, s.count(a))
    s = s.replace(a, b)
nl = '\r\n' if '\r\n' in s else '\n'
rep('gps_lead|gps_rate|phone_gps|nav_back) echo 38 ;;', 'gps_lead|gps_rate|phone_gps|nav_back) echo 38 ;; compass|call_avail|sdu|ui_upd) echo 39 ;;')
rep('phone_gps=[012]|nav_back=[012]|', 'phone_gps=[012]|nav_back=[012]|compass=[01]|call_avail=[01]|sdu=[01]|ui_upd=[01]|')
rep('fuel|gps_lead|gps_rate|phone_gps|nav_back|profile', 'fuel|gps_lead|gps_rate|phone_gps|nav_back|compass|call_avail|sdu|ui_upd|profile')
rep('gps_rate=0|phone_gps=0|nav_back=0) echo " aus" ;;', 'gps_rate=0|phone_gps=0|nav_back=0|compass=0|call_avail=0|sdu=0|ui_upd=0) echo " aus" ;; compass=1|call_avail=1|sdu=1|ui_upd=1) echo " an" ;;')
a = '                choices phone_gps "Nur zum Vergleich: Auto-GPS nicht anbieten phone_gps" "aus" 0 1 2' + nl + '            fi' + nl
b = a + ('''            if [ "$(vnum $(card_variant))" -ge 39 ] 2>/dev/null; then
                scr "AA 6.x Zusatzmeldungen (RC39)" "AA 6.x$pw"
                CPARENT="AA 6.x Zusatzmeldungen (RC39)"
                choices compass "Kompass ans Handy compass (Kurs aus GPS)" "aus" 0 1
                choices call_avail "Telefonie verfuegbar melden call_avail" "aus" 0 1
                choices sdu "Dienst im Betrieb nachmelden sdu (Test)" "aus" 0 1
                choices ui_upd "Layout im Betrieb senden ui_upd (0x8009)" "aus" 0 1
            fi
''').replace('\n', nl)
rep(a, b)
open(p, 'w', newline='').write(s)
print('ok')
