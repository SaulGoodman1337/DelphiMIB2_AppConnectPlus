# Test 2026-12-02 15:21/15:26 (RC43-AA6M, App 0.9): Auswertung

Quelle: zwei Log-Exporte aus der App (Wartung -> Logs). Ausgewaehlte Dateien in `logs/test-20261202-1526/` (Datenbanken `pers-*` nicht uebernommen).
Das ist der erste Log-Export ueber den Tunnel, und er hat funktioniert (READ/LIST ueber RC43 + Hook 0.2).

## 1. Tempolimit nur kurz sichtbar

- `aalink.log`: je Sitzung genau eine Nachricht `limit=80 debug` (56.363 s bzw. 37.572 s), `limit.txt` geschrieben (rc=33).
- `aacar.log`: `app limit 80` (1422774083), 16 s spaeter `app limit --`. aacar nimmt `{limapp}` nur, solange die Datei hoechstens 15 s alt ist.
- Ursache: Die Wiederholung alle 5 s hing an der Debug-Seite (`Handler` der Activity, `onDestroy` loeschte sie). Wer die Seite verlaesst, stoppt die Wiederholung, nach 15 s ist das Limit weg. Gleichzeitig blieb OSM 2 Minuten pausiert.
- Fix App 0.9.1: Wiederholung und Anfahrt-Simulation sind app-weit (statischer Handler/Executor), laufen ohne die Seite weiter. Jeder Sendeversuch steht in `debug.log` der App und kommt im Log-Export als `handy/debug.log` mit.

## 2. MFA-Navi "leer"

- Von der Debug-Seite kam **keine** `nav=`-Nachricht im Radio an (`aalink.log` hat keine Zeile `nav=`). Die Navi-Daten im Log stammen von Google Maps (Protokoll 1.7, `U type=8006/8007` in `nav.log`).
- aanav hat diese Daten an das Kombi gegeben (`hmi-ext.log`): 105 s `show main=25` (Wenden, 0 m, keine Strasse: Routenstart im Stand), 351 s `show main=13 dir=64 road=Antonio-Segni-Straße`, Entfernung `f18 dist=200/400 valid=true`, `rg_Status=1 (forced)`, `infoStates=0`. Die Radioseite liefert also Pfeil, Strasse und Entfernung an NAVSD, so wie am 30.11. (da hat Daniel die Pfeile gesehen).
- Offen: warum das Kombi nichts zeigt. Moegliche Gruende: Kombi stand nicht auf der Navi-Seite; zwischen 303 s und 351 s war die Fuehrung freigegeben (AA-Neustart, siehe 4). Naechster Test: Debug-Seite **ohne** laufende Google-Zielfuehrung (sonst ersetzt das Handy den Testpfeil alle paar Sekunden), Kombi auf Navi-Seite, dann `handy/debug.log` im Export pruefen.

## 3. "Nav stoppen aus der MFA nicht moeglich"

- "Zielfuehrung beenden" in der App schreibt `nav=S 2` nach nav.log; das leert nur aanav/MFA, es stoppt nicht die Navigation auf dem Handy. Ein Stopp-Befehl vom Kombi zum Handy existiert bisher nicht. Moeglicher Weg (nicht gebaut): Radio meldet dem Handy Navigationsfokus "nativ" (NavFocusNotification), dann beendet Google Maps die Fuehrung. Als Backlog-Punkt eingetragen.

## 4. SIGABRT beim AA-Neustart (Reconnect-Absturz) erstmals mit Stack

- `crash.log` (RC43, neuer SIGABRT-Logger): `sig=6`, tid 0xd, lr=libc+0x2a29c (abort). Stackwerte in libautoreceiver (Basis 0x78100000): +0x7fc44 `Autolock::~Autolock()+0x10`, +0x8839c `SensorSource::reportEnvironmentData(...)+0x164`, +0x89c24 `SensorSource::reportParkingBrakeData(bool)+0x144`.
- Deutung (Stack-Scan, keine echte Ruecklaufkette): abort im Mutex-Unlock eines `Autolock` innerhalb von `SensorSource::report*`, also vermutlich ein SensorSource-Objekt, das beim Trennen schon zerstoert war. `reportEnvironmentData` und `reportParkingBrakeData` ruft unser `car.c` (RC41, car=1) aus einem eigenen Thread auf, mit einem SensorSource-Zeiger, der bis zu 2 s alt sein darf. Danach folgt im watch.log der AA-Neustart mit `-X134`.
- Uebergeben an den RC-Thread (Fix gehoert in RC44: z. B. car.c nur aus dem OEM-Sensor-Aufruf heraus senden oder Sitzungsende abfangen). Bis dahin: Notloesung `car=0` in aa.cfg (ueber die App, Wartung -> Einstellungen).

## 5. Kleinigkeiten

- Log-Export: Eintrag `mods/log/...` (Name "...") wurde vom Pfadfilter abgelehnt. App 0.9.1 ueberspringt solche Namen.
