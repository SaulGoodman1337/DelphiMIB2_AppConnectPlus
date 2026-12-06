"""Apply the RC38 keys (gps_rate, gps_lead, phone_gps, nav_back) to an AA-Mods menu.sh that already has the RC37 page."""
import sys
p = sys.argv[1]
s = open(p, newline='').read()
if 'gps_lead' in s:
    sys.exit('already patched')
def rep(a, b, n=1):
    global s
    assert s.count(a) == n, (a, s.count(a))
    s = s.replace(a, b)
rep('vr_media|ping_to|fuel|car_name) echo 37 ;;', 'vr_media|ping_to|fuel|car_name) echo 37 ;; gps_lead|gps_rate|phone_gps|nav_back) echo 38 ;;')
rep('trace=[01]|vr_media=[01]|', 'trace=[01]|vr_media=[01]|phone_gps=[012]|nav_back=[012]|gps_rate=[0-9]|gps_rate=10|gps_lead=0|gps_lead=[1-9][0-9][0-9]|gps_lead=1[0-9][0-9][0-9]|gps_lead=2000|')
rep('huui|trace|vr_media|ping_to|fuel|profile|navtrace', 'huui|trace|vr_media|ping_to|fuel|gps_lead|gps_rate|phone_gps|nav_back|profile|navtrace')
rep('huui=0|trace=0|vr_media=0|ping_to=0|fuel=0) echo " aus" ;;', 'huui=0|trace=0|vr_media=0|ping_to=0|fuel=0|gps_lead=0|gps_rate=0|phone_gps=0|nav_back=0) echo " aus" ;; nav_back=1) echo " nur bei aktiver Zielfuehrung" ;; nav_back=2) echo " immer" ;; gps_rate=1) echo " wie das Radio liefert" ;; gps_rate=*) echo " Meldungen pro Sekunde" ;; gps_lead=*) echo " ms voraus" ;; phone_gps=1) echo " Handy-GPS statt Auto-GPS" ;; phone_gps=2) echo " Handy-GPS, auch ohne Gyro vom Auto" ;;')
a = '                choices fuel "Kraftstoff fuel" "nicht gesendet" 0 1 3 7 8\n            fi\n'
b = a + '''            if [ "$(vnum $(card_variant))" -ge 38 ] 2>/dev/null; then
                scr "AA 6.x GPS und Karte (RC38)" "AA 6.x$pw"
                CPARENT="AA 6.x GPS und Karte (RC38)"
                choices gps_rate "Auto-Position oefter senden gps_rate (pro Sekunde)" "wie das Radio liefert" 0 2 5 10
                choices gps_lead "Auto-Position vorausrechnen gps_lead (ms, gps.log)" "aus" 0 300 500 800 1200
                choices nav_back "Bei Rueckkehr zu AA die Karte holen nav_back" "aus" 0 1 2
                choices phone_gps "Nur zum Vergleich: Auto-GPS nicht anbieten phone_gps" "aus" 0 1 2
            fi
'''
rep(a.replace('\n', '\r\n') if '\r\n' in s else a, b.replace('\n', '\r\n') if '\r\n' in s else b)
open(p, 'w', newline='').write(s)
print('ok')
