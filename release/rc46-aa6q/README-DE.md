# RC46-AA6Q: neue Kartenstruktur (mods/config), sonst wie RC45-AA6P

Anlass: Daniel 2026-12-02 23:42: "Bin, Logs, Config haben alle ihre eigenen
Folder". Struktur: `docs/sd-karte-struktur.md` (Paket-Thread, 04a2a56).

## RC46-AA6Q gegenueber RC45

Im Binary standen genau zwei Kartenpfade mit dem alten Ordner `mods/aa` fest.
Beide lesen jetzt zuerst den neuen Ordner und danach den alten als Rueckfall,
damit dasselbe Binary auf einer Karte mit alter Struktur weiter laeuft:

| Was | Reihenfolge ab RC46 | Stelle |
|---|---|---|
| aa.cfg | 1. `/ramdisk/sdmods/aa.cfg` (Kopie des Overlays, unveraendert) 2. `/sdc1`, `/sdc2`, `/sdc0` je `/mods/config/aa.cfg` 3. `/sdc1`, `/sdc2`, `/sdc0` je `/mods/aa/aa.cfg` | `cfg.c`, Liste `paths[]` |
| Senderliste (radio=2) | 1. `/ramdisk/sdmods/aa_radio.list` (unveraendert) 2. `<Karte>/mods/config/radio.txt` 3. `<Karte>/mods/aa/radio.txt`; `<Karte>` aus `/ramdisk/sdmods/card` | `radio.c`, `radio_load()` |

Die Zeile `S stations=<n> from=<pfad>` in radio.log nennt, welche Datei
gelesen wurde (`/mods/config/radio.txt` oder `/mods/aa/radio.txt`, `-` = keine).

Unveraendert: alle Logs nach `<Karte>/mods/log/` (Karte aus
`/ramdisk/sdmods/card`, sonst Probe `/sdc1`, `/sdc2`, `/sdc0`), alle
Laufzeitdateien unter `/ramdisk/sdmods/` (aa_car, aa_battery, aaapp/limit.txt,
aalink/, media/, aa6_sdr, aa6_huui, aa_radio.req). Keine neuen aa.cfg-Schluessel,
deshalb kein neues Menue-Skript. Der Ordner des Binarys selbst
(`mods/bin/aa/`) steht nicht im Binary; den waehlt der Starter.

- Blob 70592 B (RC45 70408 B, Grenze 0x14000 = 81920), aa.bin sha256
  0964e159...6630cf. Binary `AndroidAuto.RC46-AA6Q` sha256
  491f45a57baee6f770b583c70c84fbc67e07a93d40603e2126628a7fb676f7c6, 553920 B.
- `build_rc46.py` legt das Paket schon in der neuen Struktur ab:
  `mods/bin/aa/AndroidAuto.RC46-AA6Q`, `mods/config/aa.cfg`, `mods/config/radio.txt`.
- Tests (nur Emulator, v62 und v7): emu_radio 117 (neu 9: config-Liste gewinnt,
  keine Liste, aa.cfg an jeder der 7 Stellen mit gepruefter Suchreihenfolge),
  emu_rc45 31, emu_rc43 86, emu_rc42 50, emu_rc41 165, emu_rc39 143, emu_rc38 128,
  emu_rc37 98, emu_gps 69, emu_bt 29, emu_rc30 18, emu_rc27 10, emu_rc26 12,
  emu_rc25 12, emu_rc24 16, emu_rc23 6, emu_rc22 21, emu_rc21 17, emu_rc20 44,
  emu_rc19 PASS. emu_rc10 bricht wie seit RC41 mit "unexpected PLT call
  0x104d94" ab (alte Suite kennt pthread_self nicht).
- Am Geraet ungetestet.

---

# RC45-AA6P: Logs ueber RAM-Puffer (Ton-Lag beim Start), Kern-Aufteilung

Auswertung und Begruendung: `docs/rc45-ton-lag-kerne-kartenwechsel.md`.

## RC45-AA6P gegenueber RC44

Anlass: Daniel 2026-12-02 18:05: "Beim Start laggt der sound extrem. Beim
Start von navi auch. Bin nicht sicher ob die sdcard einfach nur langsam ist."
Dazu die fuer heute zugesagte Kern-Aufteilung.

### logbuf=1: keine Karten-Zugriffe mehr in den AA-Threads (logbuf.c)

Bis RC44 rief jeder Logger `write()` auf seine Datei auf der SD-Karte direkt
in dem Thread auf, der die Zeile erzeugt: im Empfangs-Thread der Bibliothek
(der auch den Ton vom Handy an die Audio-Senken gibt), im Sensor- und im
Dekodier-Thread. Die Karte haengt als FAT an `devb-sd ... blk
noatime,cache=512K, dos` (boot.log), ohne commit-Option: Ein anhaengender
Schreibvorgang aktualisiert FAT und Verzeichniseintrag auf der Karte, bevor er
zurueckkehrt. Beim Sitzungsstart schreibt allein `aatrace.log` bis zu 85 Zeilen
pro Sekunde (Fahrt 2026-12-02, Lauf 4, Sekunde 4: 85 Zeilen, Sekunden 8/9: je
61), dazu aa6, gps, nav, media, profile. Jede dieser Zeilen haelt den Thread
an, bis die Karte fertig ist.

Jetzt: `oem_write()` auf eine Log-Datei (alle ueber `log_open` geoeffneten)
kopiert die Zeile nur in einen Ring im RAM (128 KiB, Platz per
compare-and-swap reserviert, Kopf des Satzes zuletzt geschrieben = fertig).
Ein eigener Thread (`lb_main`) holt die Saetze in Reihenfolge, fasst
aufeinanderfolgende Saetze derselben Datei bis 4 KiB zusammen und schreibt.
Ist der Ring voll, wird die Zeile verworfen und gezaehlt; ein AA-Thread wartet
nie. Andere Dateien (Dateitransfer in link.c, Konfiguration) werden wie bisher
direkt geschrieben. `lb_close` wartet auf den Schreiber. Der Absturz-Handler
schreibt den Rest des Rings vor seinem Bericht; `crash.log` selbst geht nie
durch den Ring. Bei hartem Ausschalten koennen die letzten Zeilen (typisch
unter 20 ms plus die Schreibzeit der Karte) fehlen.

Messung `mods/log/logio.log`, eine Zeile je 10 s mit Aktivitaet:
`<s> W n=<Schreibvorgaenge> B=<Bytes> sum_us=<Zeit in write()> max_us=<laengster
Schreibvorgang> hi=<hoechster Fuellstand> drop=<verworfene Zeilen>`.
`max_us` ist die Zeit, die vor RC45 ein AA-Thread pro Zeile stand. Damit ist
am Geraet messbar, wie langsam die Karte ist.

### cpu=1|2: Kern-Aufteilung (crash.c cpu_pin, features/cpupin)

- AA-Seite im Binary: `ThreadCtl(_NTO_TCTL_RUNMASK, Maske)` einmal je Thread,
  aufgerufen aus den Hooks, die die arbeitenden Threads ohnehin durchlaufen
  (pipeline_decode, Render-Thread, Audio-Callback rx_prio, Steuerkanal
  six_route). `ThreadCtl` liegt in libc.so.3 +0x38884 (Befehlsworte e92d4000
  e3a0c034 werden geprueft). Zeile je Thread in crash.log:
  `# cpu tid=.. mask=.. rc=..`.
- HMI-Seite: `mods/cpupin/cpupin.sh` + Hilfsprogramm `cpupin` (Quelle
  `features/cpupin/cpupin.c`) setzen fuer `j9` (HMI) und `DisplayManagement`
  die andere Maske ueber procfs `DCMD_PROC_THREADCTL` mit
  `_NTO_TCTL_RUNMASK_GET_AND_SET_INHERIT` (auch fuer spaeter erzeugte
  Threads). Es wird nichts beendet oder gestoppt. Log `mods/log/cpupin.log`.
- cpu=1: AA auf Kern 2 (Maske 2), HMI auf Kern 1. cpu=2 umgekehrt. cpu=0 aus;
  das Skript gibt dann beide Kerne wieder frei (Maske 3), AA erst nach
  AA-Neustart.
- Offen/Annahme: Welcher Prozess den Touch liest, ist nicht belegt; in der
  Prozessliste gibt es keinen eigenen Touch-Treiber, angenommen ist
  DisplayManagement. Am Geraet noch nicht gelaufen.

### Schalter, Menue, Tests

- aa.cfg: `logbuf=1`, `cpu=1` (im Testpaket an). struct cfg: BUF_SIZE 1516
  (-12: zwei Schluessel, Zeiger auf den Ring).
- Menue: `menu_rc45.py` (nach menu_rc42.py), Eintraege logbuf und cpu auf der
  Seite "AA 6.x Zusatzmeldungen" (dann 8 Eintraege).
- emu_rc45 31 Pruefungen (Ring: Reihenfolge, Zusammenfassen, Umlauf, voller
  Ring, Fremd-fd, Absturz-Flush; cpu: ein ThreadCtl je Thread, Masken,
  falsche libc), alle aelteren Suiten gruen.
- Binary `AndroidAuto.RC45-AA6P` sha256 7ba2c976...8cff54, 553736 B, Code
  70408 B von 0x14000.


## RC44-AA6N gegenueber RC43

Anlass: Test 2026-12-02 15:2x mit RC43. `crash.log` (SIGABRT-Logger) zeigt sig=6
im Thread 0xd, Stapel mit `Autolock::~Autolock()+0x10` (lib+0x7fc44),
`SensorSource::reportEnvironmentData+0x164` (lib+0x8839c) und
`SensorSource::reportParkingBrakeData+0x144` (lib+0x89c24); Videoobjekt schon
abgebaut (ready=0, win=0). Danach Neustart mit `-X134`. Logs:
`logs/test-20261202-1526/`.

Ursache (eigener Code, car.c seit RC41): Der car-Thread rief
`SensorSource::report*` selbst auf, mit dem Zeiger aus dem letzten
Tempo-Aufruf von VW, bis zu 2 s alt. Beim Sitzungsende zerstoert VW das
SensorSource-Objekt; in diesen 2 s traf unser Aufruf ein zerstoertes Objekt,
der Mutex darin war ungueltig, die Bibliothek ruft dann `abort()`.
Der GPS-Takt-Thread (gps_rate, RC38) hatte dieselbe Luecke (bis 1,2 s nach dem
letzten Fix, nur bei Fahrt).

Fix:

1. **car.c**: Der Thread liest nur noch die Datei und merkt vor, was zu senden
   ist (`due`, `out[]`). Gesendet wird in `car_flush`, aufgerufen aus dem
   Wrapper `gps_spd` direkt nach VWs eigenem `reportSpeedData`: gleicher
   Thread, gleiches Objekt wie der VW-Aufruf, der gerade zurueckkam. Ein alter
   Zeiger wird nirgends mehr benutzt. Verzoegerung hoechstens bis zum naechsten
   Tempo-Aufruf von VW.
2. **gps.c / pipeline.c**: `pipeline_uninit` (VW baut das Video ab, das
   passiert vor dem Loeschen der Sitzungsobjekte) ruft `gps_quiesce`: `live=0`,
   wartet bis ein laufender `gps_tick` aus der Bibliothek zurueck ist (`busy`,
   hoechstens 200 ms), loescht die gemerkten Zeiger. `gps_tick` sendet nur bei
   `live=1`; `live` wird erst beim naechsten dekodierten Bild wieder 1.
   Nebenwirkung: Ohne laufendes Video (AA im Hintergrund) gibt es keine
   Zwischenpositionen, VWs 1-Hz-Positionen laufen normal weiter.

Grenze: Punkt 2 stuetzt sich auf die Reihenfolge "Video-Abbau vor
Objekt-Loeschung", belegt durch den Absturz-Log (Video war schon abgebaut).
Punkt 1 haengt an keiner Annahme.

Keine neuen aa.cfg-Schluessel, Menue unveraendert. Tests: emu_rc41 165
(Senden nur aus dem VW-Aufruf, nichts nach Sitzungsende, neue Sitzung nur auf
neuem Objekt), emu_gps 69 (nach pipeline_uninit kein Senden, spaeter VW-Fix
schaltet nicht wieder ein), alle aelteren Suiten gruen.
Binary `AndroidAuto.RC44-AA6N` sha256 acc62c55...446c6f, 552124 B.

Der Absturz vom 2026-12-02 08:20:52 (RC37, vor car.c) ist damit nicht
erklaert; er bleibt offen und wird vom SIGABRT-Logger erfasst.

## RC43-AA6M gegenueber RC42

Anlass: Daniel 2026-12-02: "Bau die APP und image so um dass wir über die APP zukünftig Versionsnummer und changelog sehen, zips flashen können, logs exportieren für debugging, alle settings bearbeiten und Bau in das image image eine fallback Funktion ein" und "Bau in die APP debug Funktionen ein wie das senden von tempolimits, Pfeile ans MFA usw." Vorgabe: keine Pruefsummen, keine Kopplung, Videoruckeln waehrend Uebertragungen ist egal.

- Enthaelt den SIGABRT-Logger aus dem RC-Thread (crash.c, Commit 501a027 als db67983): auch `abort()` (z. B. -X134 beim Wiederverbinden) landet in `mods/log/crash.log`. Einen Fix fuer den Absturz beim Wiederverbinden enthaelt RC43 nicht.
- Gleicher Schalter `link=1`, keine neuen aa.cfg-Schluessel, Menue unveraendert (Eintrag "link" ab RC42 gilt auch fuer RC43).
- **Neue Text-Schluessel** (Steuernachricht 0x4d32, wie `limit=`):
  - `nav=<zeile>`: eine Zeile fuer `<Karte>/mods/log/nav.log`, als haette das Handy sie geschickt. aanav (HMI-Erweiterung) liest diese Datei und zeigt Pfeil, Strasse und Entfernung in der MFA. Formate wie nav.c: `S 1` (Zielfuehrung aktiv), `T side=<1 links|2 rechts|3> ev=<NextTurnEvent 0..19> ang=<Grad> num=<Ausfahrt> img=0 rlen=0 road=<UTF-8 als Hex>`, `D m=<Meter> s=<Sekunden> e3=<Anzeigewert*1000> u=<Einheit>`, `S 2` (Ende). Bei navtrace=1 geht die Zeile durch den Ring von nav.c (gleicher Zeitstempel `s.ms` wie echte Zeilen), sonst wird sie mit SIX-Zeit direkt angehaengt.
  - `ram=<rel>|<text>`: schreibt `/ramdisk/sdmods/<rel>` (z. B. `aa_battery`, `media/now.txt`); `\n` im Text wird ein Zeilenumbruch. Fuer Testwerte der MFA-Seiten.
- **Binaerbefehle** (neuer Typ 0x4d34 vom Dongle, Antwort 0x4d33 zum Handy), in `six_route` an `link_bin` (link.c):

  | op | Name | Argumente | Antwort |
  |---|---|---|---|
  | 1 | INFO | - | Text `RC43-AA6M card=<karte> link=<0/1> nav=<navtrace aktiv> wopen=<datei offen>` |
  | 2 | READ | off u32, len u16, pfad | bis 4000 Bytes ab off (fopen/fseek/fread), Status 1 = Dateiende |
  | 3 | OPENW | mode u8 (0 neu, 1 anhaengen), pfad | legt fehlende Elternordner an (mkdir), Status |
  | 4 | WRITE | off u32, daten | **keine Antwort bei Erfolg**; off muss der Zahl seit OPENW geschriebener Bytes entsprechen, sonst -5 |
  | 5 | CLOSE | - | u32 geschriebene Bytes (auch bei einem zweiten CLOSE, dann Status -4) |
  | 6 | REMOVE | pfad | Status |
  | 7 | LIST | start u16, pfad | Byte "mehr", dann `name\n`... (bis 4000 Bytes), ohne `.` und `..` |
  | 8 | MKDIR | pfad | Status |

  Status: 0 ok, 1 Dateiende, -1 Pfad abgelehnt, -2 Oeffnen/Schreiben fehlgeschlagen, -3 fseek, -4 keine Datei offen, -5 falscher Offset, -6 kein Verzeichnis, -7 unbekannt.
  Pfade: relativ zur Karte (`mods/log/aa6.log`, Karte aus `/ramdisk/sdmods/card`) oder `ram/<rel>` fuer `/ramdisk/sdmods/<rel>`. Abgelehnt: leer, ueber 120 Zeichen, fuehrendes `/`, `..`, `\`, Leer- und Steuerzeichen. Damit ist ausserhalb der Karte und der Ramdisk nichts erreichbar (AP-Schutzliste ausgeschlossen), und es gibt keinen Befehl, der etwas ausfuehrt.
- **Antwort zum Handy:** `link_reply` baut `4d 33 op seq_hi seq_lo status daten` in `link_out` (4096+8 Bytes in six_state) und schickt es mit der Original-Funktion `MessageRouter::queueOutgoing` (Zeiger `s->qout`, Router-Objekt beim ersten eigenen Senden in `six_qout` gemerkt, `s->router`) auf Kanal 0. Das ist dieselbe Senderoutine, die RC31 fuer eigene Steuernachrichten benutzt; Verschluesselung und Fragmentierung macht die VW-Bibliothek.
- **Dongle-Seite (Hook mib2link 0.2):** kopiert jede 0x4d33-Antwort in eine Ausgangsliste (die App holt sie per WebSocket `get`) und ersetzt den Frame durch einen PingRequest (`00 0b 08 00`), den das Handy wie jeden Ping beantwortet. Grund: aa-proxy-rs kann im Lesepfad nichts verwerfen (WASM-Drop wird zu SendBack und weitergeleitet), `replace_current` aendert dagegen das weitergeleitete Paket. Das Handy sieht so nie einen unbekannten Typ.
- Logzeilen aalink.log v2: zusaetzlich `s.ms B op=<op> seq=<seq> st=<status> len=<bytes> <pfad>`. Stille Befehle (READ/LIST ok, WRITE ok) werden nicht geloggt, damit ein Log-Export das Log nicht aufblaeht.
- PLT-Adressen (aus .rel.plt, Stub -> GOT): remove 0x1049d4, fopen 0x104c8c, fseek 0x104f80, fread 0x104c74, fclose 0x104c50, memcpy 0x104944; bekannt: open 0x1048c0, read 0x104b30, write 0x104d04, close 0x104d64, mkdir 0x104a28. AndroidAuto importiert kein lseek, rename, opendir oder stat; deshalb fseek fuer READ und Verzeichnisse ueber `read()` auf den Verzeichnis-Deskriptor (QNX-dirent: ino 8, offset 8, reclen s16 @16, namelen s16 @18, name @20).
- Codegrenze im Blob von 0x10000 auf 0x14000 (aa.ld ASSERT, build CODE_MAX).
- Binary `AndroidAuto.RC43-AA6M`: sha256 f5770cfeaee9dd91e98d83593cd3e7d3b4679f36b83a7d640b1e084e6cae384a, 551650 Bytes, aa.bin f0eca4cbc7eb1a160167b9fce14dc1ae7dc833f4d19d493588ac2d31ebc82b1d. Bau: `sh build_blob.sh; python3 build_rc43.py <RC19-ZeroCopy> <out>`.
- Tests (nur Emulator): emu_rc43 86 (Dateisystem-Mock inkl. ganzer dirent-Saetze), emu_rc42 50, rc41 161, rc39 143, rc38 128, rc37 98, rc30, rc27, rc26, rc25, rc24, rc23, rc22 21, rc21, rc20, gps, bt, radio.
- Nicht auf dem Geraet belegt: Senden ueber `queueOutgoing` aus dem Empfangsthread (bei RC31-Steuernachrichten bisher ohne Geraete-Beleg), Groesse 8 KB je Kanal-0-Frame (die App faellt bei fehlendem Fortschritt selbst auf 4000 Bytes zurueck), dirent-Layout auf FAT.

Zeilenformat aalink.log (v2):

    s.ms L #<zaehler> len=<n> <text>              Text-Nachricht der App
    s.ms W <datei> rc=<bytes|-1>                  Datei geschrieben (limit, nav, ram)
    s.ms E bad message len=<n>                    abgelehnt
    s.ms B op=<op> seq=<seq> st=<status> len=<n> <pfad>   Binaerbefehl

# RC42-AA6L (Basis): Verbindung Handy-App -> Radio durch den Android-Auto-Datenstrom (link)

Gesamtübersicht aller RCs und Hooks: `docs/OVERVIEW.md` (PR #69). Liste aller AA-6.x-Funktionen: `docs/aa6-protokoll-funktionen.md`. Bauplan fuer den Vollausbau: `docs/aa6-roadmap-vollausbau.md`. Der ganze Weg App -> Dongle -> Radio -> MFA: `docs/analysis/aa-link-app-radio.md`.

Hinweis zur Nummer: als RC40 angekuendigt, dann auf die RC41-Quelle (xrcoa7 b2ead14) umgezogen und deshalb RC42. RC40 gibt es nicht.

## RC42-AA6L gegenueber RC41

Anlass: Daniel 2026-12-02, das Tempolimit aus OpenStreetMap soll von der eigenen Android-App ins Kombi. Das Handy-WLAN haengt am aa-proxy-rs-Dongle, Bluetooth-PAN und RFCOMM sind am Radio nicht nutzbar. Der einzige Weg, der ohnehin steht, ist die Android-Auto-Verbindung selbst.

- Neues Modul `link.c`, Schalter `link=1`. Kein neuer Hook und keine neue Aufrufstelle: `six_route` (Controller-Wrapper aus RC31, Kanal 0) gibt jede Steuernachricht vom Typ `0x4d32` an `link_msg` und liefert 0 zurueck. Die VW-Bibliothek sieht den Typ nie (keine "unexpected message"-Antwort), auch nicht bei link=0; dann wird die Nachricht ohne Wirkung verworfen. `link=1` allein setzt den Controller-Wrapper (wie bye/trace).
- Absender ist der WASM-Hook `mib2link` im aa-proxy-rs auf dem Dongle (`features/aa-link/dongle-hook`): er setzt einen zusaetzlichen Frame Kanal 0, Flags verschluesselt + erster + letzter, Nutzlast = 2 Byte Typ + Text in den Strom Handy -> Radio. Das Handy selbst sendet den Typ nie.
- Nachrichtenformat: Text `schluessel=wert`, druckbares ASCII, 3 bis 200 Bytes, Schluessel `[a-z0-9_]{1,16}`. Alles andere: Zeile `E bad message len=` und verworfen.
- `limit=<wert>` -> `/ramdisk/sdmods/aaapp/limit.txt`. Das ist die Datei, die die HMI-Erweiterung aacar als `{limapp}` liest (erstes Wort km/h oder `frei`, gueltig solange die Datei hoechstens 15 s alt ist, PR #65). Jeder andere Schluessel -> `/ramdisk/sdmods/aalink/<schluessel>.txt` (liest noch niemand; Platz fuer spaetere Funktionen der App).
- Schreiben ohne Luecke fuer den Leser: `open(O_WRONLY|O_CREAT)` ohne O_TRUNC und ein einziges `write` mit einem auf 32 Zeichen mit Leerzeichen aufgefuellten Satz plus Zeilenende (33 Bytes). Werte ueber 32 Zeichen: ganzer Text, dann mit O_TRUNC. Jede Nachricht schreibt die Datei neu, damit ihre Zeit frisch bleibt. Fehlt das Verzeichnis, legt das Modul es an (`mkdir`, PLT 0x104a28, aus .rel.plt des Programms bestimmt; die bekannten Adressen open 0x1048c0, write 0x104d04, close 0x104d64 kommen mit demselben Verfahren heraus).
- Laeuft im Empfangsthread: je Nachricht ein kleiner Schreibzugriff auf die Ramdisk. In `mods/log/aalink.log` steht eine Zeile nur bei geaendertem Text und bei jeder 12. Wiederholung (bei einer Nachricht alle 5 s also einmal pro Minute), Schreibfehler immer.
- Zustand in `six_state` (link_open, link_fd, link_n, link_rep, link_len, link_last[200]), kein eigener Zeiger in struct cfg. Neuer Schluessel K_LINK; BUF_SIZE 1532 -> 1528, struct cfg bleibt 0x70c. Menue: `menu_rc42.py` (Eintrag auf der Seite "AA 6.x Zusatzmeldungen (RC39)").
- Der Trace (trace=1) zeigt die Nachricht als `< ch=0 type=4d32`.
- Binary sha256 1afbe0a4ba2c516668e3a4fa514127332b1394ad6d70e2bf27a8c96afa9a3705 (547852 Bytes), aa.bin c9bdb5fe0a983d9ef920ed15f53fb9828ad4e25cde52dcb703e6a35231baddc7. Nur Emulator: emu_rc42 50, emu_rc41 161, emu_rc39 143, emu_rc38 128, emu_rc37 98, emu_radio 108, emu_gps 66, emu_bt 29, emu_rc30 18, emu_rc27 10, emu_rc26 12, emu_rc25 12, emu_rc24 16, emu_rc23 6, emu_rc22 21, emu_rc21 17, emu_rc20 44, emu_rc19 PASS, jeweils v62 und v7. emu_rc10 bricht wie schon bei RC41 mit "unexpected PLT call 0x104d94" ab (die alte Suite kennt pthread_self aus RC22 nicht).
- Nicht belegt, weil nicht auf dem Geraet gelaufen: ob die VW-Bibliothek einen Frame mit unbekanntem Typ auf Kanal 0 unveraendert bis zu `Controller::routeMessage` durchreicht (so ist der Wrapper seit RC31 fuer Typ 23 gebaut; in den bisher gesicherten Geraete-Logs steht aber noch keine einzige U- oder B-Zeile, der Weg ist also auf dem Geraet nicht belegt), und ob mkdir auf /ramdisk/sdmods vom AndroidAuto-Prozess aus erlaubt ist (sonst Zeile `W ... rc=-1`; dann legt das Startskript das Verzeichnis an).

Zeilenformat aalink.log:

    s.ms L #<zaehler> len=<n> <text>     Nachricht der App wie empfangen
    s.ms W <datei> rc=<bytes|-1>         Datei geschrieben (33 = normaler Satz)
    s.ms E bad message len=<n>           abgelehnt

# RC41-AA6C: Fahrzeugwerte ans Handy (Basis, unveraendert uebernommen)

## RC41-AA6C gegenueber RC39

Stufe 2 der Roadmap. Neues Modul `car.c`, Schalter `car=1`.

- Quelle: Die HMI-Erweiterung (aacar, Schalter feed=1, Branch n7xiz0 cfc83b0) schreibt jede Sekunde `/ramdisk/sdmods/aa_car`, eine Zeile `name=zahl` je Wert. Laut Geraete-Log liefert das Auto pbrake, range_km, temp_c10 und light. rpm, steer_deg10 und wheel_* (ESP-Radgeschwindigkeit, gerundet, keine Ticks) kommen nur im Zustand High-Frequent-ViewOption 2, odo_km nur mit Abo auf BCTotalDistance; fuel_pct und door gibt es nicht. Genutzt werden deshalb vorerst die vier sicheren Werte.
- Dienstliste: `six_sens` haengt die Sensortypen 6 (FUEL), 7 (PARKING_BRAKE), 11 (ENVIRONMENT) und 17 (LIGHT) an den SensorSourceService (Maske `CAR_SENSORS`; six_sens nimmt jetzt eine Bitmaske statt des einzelnen Kompass-Schalters).
- Meldung: Thread `car_main` ruft jede Sekunde `car_tick`: Datei lesen (hoechstens 511 Bytes), parsen, je Wert die Bibliotheksfunktion rufen, wenn er sich geaendert hat, und alle fuenf Sekunden alle vorhandenen Werte:
  - pbrake -> `reportParkingBrakeData(bool)` lib+0x89ae0
  - range_km (0 bis 1999) -> `reportFuelData(false, 0, true, range_km*1000, true, range_km < 60)` lib+0x89c48. Einheit Meter ist angenommen, nicht belegt.
  - temp_c10 (-60,0 bis 80,0 Grad) -> `reportEnvironmentData(true, temp_c10*100, false, 0, false, 0)` lib+0x88238
  - light 0/1/2 -> `reportLightData(true, light+1, false, 0, false, false)` lib+0x8ae4c (HeadLightState OFF/ON/HIGH)
  Jede Funktion wird nur genutzt, wenn ihr Prolog stimmt (v62 und v7 gleich). Die Bibliothek sendet nur, wenn das Handy den Typ abonniert hat.
- SensorSource-Zeiger: der des letzten OEM-Sensoraufrufs, den der gps.c-Wrapper `gps_spd` gesehen hat (`sself`, `sself_ms`), hoechstens 2 s alt. Nach Sitzungsende ruft der Thread also nichts mehr. Deshalb braucht car=1 auch gps=1.
- Log `mods/log/carsens.log`: `B fns= thread=`, `C pbrake= range_km= temp_c10= light=` bei jeder Aenderung, `E no file` bzw. `E no sensor source` einmal je Zustand.
- Neuer Schluessel K_CAR, Zeiger `car` in struct cfg; BUF_SIZE 1540 -> 1532, struct cfg bleibt 0x70c. Menue: `menu_rc41.py` (Eintrag auf der Seite "AA 6.x Zusatzmeldungen (RC39)").
- Binary sha256 8665be1ba8c051bc7b728defc0e1850dfb6fb3fb9553cea590d9119d9db3122a (546404 Bytes). Nur Emulator: emu_rc41 161, emu_rc39 143, emu_gps 66, emu_rc38 128, emu_radio 108, emu_rc37 98, aeltere Suiten gruen, v62 und v7.
- Nicht belegt: ob das Handy die vier Typen abonniert und was es damit macht (volle Tastatur bei angezogener Feststellbremse, Reichweite in Maps, Temperatur). Das zeigen gps.log (P-Zeilen mit type=6/7/11/17) und aatrace.log.

## RC39-AA6F gegenueber RC38

Stufe 1 der Roadmap (Daniel 2026-12-02: volles Feature-Set). Kein neuer Hook, alles in den vorhandenen Wrappern.

- `compass=1`: `six_sens` haengt Sensor {type 2 COMPASS} an den SensorSourceService der Dienstliste (nicht bei phone_gps=2). gps.c ruft `SensorSource::reportCompassData(int bearing_e6)` (lib+0x8a45c, Prolog e52de004 e24dd00c) mit dem Kurs jeder VW-Positionsmeldung und jeder Zwischenmeldung (gps_rate), nur wenn Kurs und Tempo geliefert sind und das Tempo ueber 1,5 m/s liegt. Die Bibliothek sendet selbst nur, wenn das Handy Sensor 2 abonniert hat (SensorSource+0x30). Braucht gps=1. Quelle ist der GPS-Kurs, kein Magnetkompass: im Stand kommt nichts.
- Einmal-Nachrichten je Sitzung (`six_post`): `six_accept` (erste ChannelOpenResponse nach der Dienstliste) setzt `post`; die naechste regulaere ausgehende Nachricht in `six_qout` loest den Versand aus, im Kontext des Threads, der ohnehin gerade sendet, ueber die echte MessageRouter::queueOutgoing. Atomar entnommen, also genau ein Thread sendet.
  - `call_avail=1`: Steuerkanal Typ 24 CallAvailabilityStatus {1 call_available = true} (00 18 08 01).
  - `sdu=1`: Steuerkanal Typ 26 ServiceDiscoveryUpdate {1 Service}: der Sensor-Dienst, wie er in der Liste stand (Kopie in `s->sens`). Reiner Test, was das Handy damit macht; Baustein fuer Radio/Medien.
  - `ui_upd=1`: Videokanal 0x8009 UpdateUiConfigRequest {1 AdditionalVideoConfig} mit den aktuellen ui-Werten (`six_avc`), sobald `six_vroute` den Videokanal gesehen hat (`vch`). Die Antwort 0x800A kennt die 1.3-Bibliothek nicht; `six_vroute` nimmt sie an, schreibt sie in aa6.log (`P phone answered ...`) und reicht sie nicht weiter. Der Video-Wrapper wird dafuer auch ohne huui gesetzt.
- aa6.log: Kopfzeile `# cfg39`, Zeilen `P sent <Name> ch= len=`. Die Nachrichten stehen auch im Trace.
- Paket: `ui_hide=1` (Uhr des Handys ausblenden) eingeschaltet, damit die Funktion sichtbar getestet wird.
- Diagnose-Nachrichten (0x800B AudioUnderflow, 0x8013 MediaStats, 0x8015) schreibt der Trace aus RC36 mit; eine Klartext-Auswertung im Blob ist nicht gebaut.
- Neue Schluessel K_COMPASS, K_CALLAV, K_SDU, K_UIUPD; BUF_SIZE 1556 -> 1540, struct cfg bleibt 0x70c. Menue: `menu_rc39.py` (Seite "AA 6.x Zusatzmeldungen (RC39)").
- Binary sha256 33e5aae547a711bd974e6e38c1e51c532dff29a0d22555b2a842c93fe68a4496 (543644 Bytes). Nur Emulator: emu_rc39 143, emu_gps 66, emu_rc38 128, emu_radio 108, emu_rc37 98, aeltere Suiten gruen, v62 und v7.
- Nicht belegt: wie das Handy auf 24, 26 und 0x8009 reagiert. sdu kann im schlechtesten Fall die Verbindung kosten (kein Sicherheitsnetz); dann sdu=0.

## RC38-AA6G gegenueber RC37

Anlass: Daniel meldet auf der Fahrt am 2026-12-02, dass die Position auf der AA-Karte etwas nachhinkt ("gestern schon"), und will keine Abschaltung, sondern eine Korrektur.

Befund aus gps.log vom 2026-12-01 (RC34-Test): Das Handy abonniert vom Auto die Sensoren 1 (Ort), 8, 10, 13 und 21 (Satelliten), aber weder Tempo (3) noch Gyro (20). Es nutzt also die Auto-Position, bekommt sie von der VW-Seite etwa einmal pro Sekunde und kann zwischen zwei Meldungen nicht selbst weiterrechnen. Wie alt eine Meldung beim Senden ist, war bisher nicht im Log.

- `gps_rate=<n>` (2 bis 10 pro Sekunde, 0/1 = aus; im Paket 5): Daniels Vorschlag vom 2026-12-02 ("das Radio oefter senden lassen, einstellbar"). `gps_loc` merkt sich jede Meldung der VW-Seite (`gps_fix_keep`, Seqlock `seq`), ein eigener Thread `gps_main` ruft alle 1000/n ms `gps_tick`: letzte Position, weitergerechnet um (Alter + gps_lead) mit dem aktuellen Tempo (aus dem Tempo-Report `gps_spd`, den AA periodisch aufruft, sonst Tempo der Meldung) entlang des Kurses; der Kurs dreht mit der Rate der letzten zwei Meldungen weiter (hoechstens 45 Grad/s). Gesendet wird ueber dieselbe Bibliotheksfunktion reportLocationData mit dem Zeitstempel der letzten Meldung (LocationData.timestamp ist im Protokoll deprecated, das Handy stempelt beim Empfang). Bedingungen: Handy hat Sensor 1 abonniert, letzte VW-Meldung juenger als 1200 ms und aelter als eine halbe Periode, Tempo ueber 1,5 m/s, Tempo und Kurs vorhanden. Die VW-Quelle selbst wird nicht umgestellt: ob NavCore/DSI schneller liefern kann, ist nicht untersucht; die echte Rate zeigt `n=` in gps.log.
- Risiko gps_rate: zweiter Thread ruft reportLocationData parallel zum OEM-Sensor-Thread, und der gemerkte `self`-Zeiger gilt nur, solange die Sitzung steht (Schutz: nur bis 1200 ms nach der letzten VW-Meldung). Auf dem Geraet noch nicht gelaufen; bei Absturz crash.log und gps_rate=0.
- `gps_lead=<ms>` (0 bis 2000, 0 = aus; im Paket 300): `gps_loc` (GOT-Wrapper um SensorSource::reportLocationData aus RC28) verschiebt lat/lon vor der Weitergabe um Tempo x gps_lead entlang des Kurses (`gps_ahead` in gps.c). Nur wenn Tempo und Kurs geliefert sind, 1,5 m/s < Tempo < 80 m/s, Kurs 0 bis 360 Grad, Breite unter 85 Grad. Alle anderen Werte (Zeitstempel, Genauigkeit, Hoehe, Tempo, Kurs) bleiben unveraendert. Ganzzahlrechnung ohne Divisionshelfer: Sinustabelle Q15 in Gradschritten, 1e-7 Grad Breite = 11,132 mm, Laenge geteilt durch cos(Breite) per Schiebe-Subtraktion. Fehler unter 2 Prozent der Verschiebung.
- gps.log v3: jede L-Zeile zeigt die gesendete Position und zusaetzlich `ts=hi:lo` (Zeitstempel der VW-Seite, hex) und `d=` (mm vorausgerechnet). `x=` zaehlt die eigenen Zwischenmeldungen. B-Zeile mit `lead= rate= thread=`. Der Hook haengt weiter an `gps=1`; ohne gps=1 wirkt gps_lead nicht.
- `phone_gps=1|2` (Standard 0, nur zum Vergleich): `six_sens` in six.c nimmt aus dem SensorSourceService der Dienstliste die Sensoren 1 und 21 und location_characterization (Feld 2) heraus, bei 2 auch 20, 19, 14 und 2. Dann nimmt das Handy sein eigenes GPS. aa6.log: `# cfg38 phone_gps=` und `S sensors dropped= kept=`.
- `nav_back=1|2` (1 = nur bei aktiver Zielfuehrung, im Paket; 2 = immer. Daniels Wunsch 2026-12-02: Karte nach Rueckkehr zu AA wieder beim eigenen Auto): Das Protokoll kennt keine Nachricht "Karte zentrieren". `six_vfocus` (GOT-Wrapper um VideoSink::setVideoFocus aus RC31) schickt beim Wechsel von NATIVE/NATIVE_TRANSIENT (2/3) nach PROJECTED (1) nach dem Weiterreichen einmal KEYCODE_NAVIGATION (65538, steht in VWs keycodes_supported laut SDR im aa6.log) als Druck und Loslassen ueber InputSource::reportKey (lib+0x7900c, Prolog e52de004 e24dd014 geprueft, v62 und v7 gleich). InputSource-Zeiger stammt aus dem ersten Touch der Sitzung (`s->input`); vorher und beim ersten Fokus der Sitzung geht nichts raus. aa6.log Zeile `K nav key sent after focus 2 -> 1 rc=`. nav_back setzt den Touch/Fokus-Hook auch ohne touch=; dann gilt fuer den Touch-Abbruch act=3 wie bei touch=1. Kopplung an die Zielfuehrung (Daniel: "nur druecken wenn aktiv navigiert wird"): `nav_active()` in nav.c. Aktiv = letzter NavigationStatus ACTIVE (1) oder REROUTING (3), gemerkt in `cb_status` und zusaetzlich direkt aus 0x8003 in `nav_route`; hat das Handy nie einen Status geschickt, zaehlt eine Fuehrungsnachricht (0x8004 bis 0x8007, Abbiege-/Distanz-Callback) in den letzten 30 s. Braucht das Navi-Modul (navtrace=1). Ohne aktive Fuehrung steht `K no nav key ...` im aa6.log. Nicht belegt: ob das Handy auf die Taste hin die Karte zentriert oder nur Maps nach vorn holt (auch wenn vorher eine andere AA-App offen war).
- Neue Schluessel K_PGPS, K_GLEAD, K_GRATE, K_NAVBACK; BUF_SIZE 1572 -> 1556, struct cfg bleibt 0x70c.
- Menue: `menu_rc38.py` traegt die vier Schluessel in menu.sh ein (Seite "AA 6.x GPS und Karte (RC38)": gps_rate 0/2/5/10, gps_lead 0/300/500/800/1200, nav_back 0/1/2, phone_gps 0/1/2).
- Binary sha256 7ef9dd1d64a8293f633f37e28f0271de7c08072487bf8ba66f6ff8a21454bf09 (541628 Bytes). Nur Emulator: emu_rc38 128, emu_gps 58, emu_radio 108, emu_rc37 98, aeltere Suiten wie bei RC37, v62 und v7.
- Nicht belegt: 300 ms ist ein Schaetzwert. Ob die Verzoegerung wirklich aus dem Alter der Auto-Position kommt und wie gross sie ist, zeigen erst gps.log (Rate ueber n=, ts=) und der Vergleich mit phone_gps=1 auf dem Geraet.

## RC37-AA6S gegenueber RC36

Erste Punkte aus Daniels Wunschliste vom 2026-12-02, alle als Zusatz im umgeschriebenen ServiceDiscoveryResponse (`six_sdr`, `six_svc` in six.c). Kein neuer Hook.

- `vr_media=1`: session_configuration (Feld 13) bekommt Bit 8 CAN_PLAY_NATIVE_MEDIA_DURING_VR. Fehlt Feld 13, wird es angehaengt.
- `car_name=<Text>`: display_name (Feld 14), hoechstens 32 Zeichen.
- `ping_to=<ms>` (1000 bis 30000): connection_configuration (Feld 16) {1 ping_configuration {1 timeout_ms}}.
- `fuel=<1..12>`: supported_fuel_types (Feld 3) im SensorSourceService (Service-Feld 2), nur wenn dort noch keins steht.
- Sicherheitsnetz wie bisher: nach zwei abgelehnten Listen geht die Originalliste raus (strip-Modus fuegt nichts davon ein).
- Neue Schluessel K_VRMEDIA, K_PING, K_FUEL, Text S_CAR_NAME; BUF_SIZE 1588 -> 1572, struct cfg bleibt 0x70c. aa6.log hat eine zweite Kopfzeile `# cfg37`.
- Binary sha256 c32b551f0a3593d69a790457d46c207d69a51c83ce0aac96e9c5adc195fc6c5b (537732 Bytes). Nur Emulator: emu_rc37 98, emu_radio 108, alle aelteren Suiten gruen, v62 und v7.
- Ob und wie das Handy die Angaben nutzt, ist nicht belegt und muss die Fahrt zeigen (aatrace.log, aa6.log).

## RC36-AA6T gegenueber RC35

Zweck: ein einziger Test soll die offenen Fragen klaeren (Radio-Variante v1/v2, Medien vom Auto, Design-Anfrage 0x8011, Audio-Setup). Dazu schreibt `trace.c` jede Protokollnachricht jedes Kanals in beide Richtungen nach `mods/log/aatrace.log` (aa.cfg `trace=1`).

- Eingehend: Slot 7 (routeMessage) jedes Endpunkts in der Diensttabelle des GalReceivers (gal+0x100, Plaetze 1 bis 32) wird in einer eigenen vtable-Kopie je Objekt (64 Worte) durch `tr_route` ersetzt. Die Bibliothek und ihre vtables bleiben unveraendert. Kanal 0 kommt aus `six_route` (Controller-Kopie aus RC31).
- Ausgehend: `six_qout` (GOT-Hook MessageRouter::queueOutgoing, lib+0x11b3cc) und `six_cmq` (ChannelOpenResponse, lib+0x11b64c). Antworten der eigenen Module (radio.c, huui) rufen die Bibliotheksfunktion direkt und stehen in radio.log bzw. aa6.log.
- Begrenzung: je (Richtung, Kanal, Typ) 3 Nachrichten komplett (bis 768 Bytes), 27 gekuerzt (32 Bytes), danach nur Zaehler (N-Zeilen bei 100, 1000, ... und beim naechsten Sitzungsstart).
- Reihenfolge in nav_gal_start: six_video (RC35) vor tr_gal. Der Trace liegt als aeusserer Wrapper ueber dem huui-Wrapper, spaetere Starts stapeln nichts (Emulator-Test "later starts do not stack wrappers").
- Neuer Schluessel `trace` (K_TRACE), BUF_SIZE 1596 -> 1588, struct cfg bleibt 0x70c.
- Binary sha256 0e99f45fb2a4552dd41d399c5129feccf1d40182937a99875df6a485304f95e4 (536820 Bytes). Nur Emulator: emu_radio 108, emu_rc36 91 Checks, alle aelteren Suiten gruen, mit v62 und v7.

Zeilenformat aatrace.log:

    s.ms B gal=<x> eps=<n>                      Sitzungsstart
    s.ms E id=<n> obj=<x> vptr=<x> route=<x>    Endpunkt umgehaengt
    s.ms < ch=<n> type=<hex> len=<n> #<k>       Handy -> Radio, danach "  hex <offset> <daten>"
    s.ms > ch=<n> type=<hex> len=<n> #<k>       Radio -> Handy
    s.ms N <richtung> ch=<n> type=<hex> count=<n>

## RC35-AA6U gegenueber RC34

- Befund Geraet (RC34, 2026-12-01): Neuanmeldung und cmedia-Fix wirken (4 Sitzungen, Dienste 9 bis 13 jedes Mal da). Das Handy oeffnet Radio- und Medienkanal, schickt dort aber nichts, auch nicht nach RadioStateNotification.
- Neu: In jeder Sitzung schickt das Handy auf Kanal 1 (Video) Typ 32785 = 0x8011 (UpdateHuUiConfigRequest, 731 Bytes). Die 1.3-Bibliothek antwortet "unexpected message". huui=1 schreibt die Nachricht komplett nach aa6.log (Zeilen H), huui=2 beantwortet sie zusaetzlich mit leerem 0x8012. Sicherheitsnetz: /ramdisk/sdmods/aa6_huui.
- Hook: Objekt in der Diensttabelle Platz 1 (VideoSink, vptr lib+0x117358), eigene vtable-Kopie (32 Worte), Slot 7 routeMessage.
- Binary sha256 69f57217680a1bb26c16c33c629ca5f81daac9ef8aee20450a44208ded6e7451 (534252 Bytes), nur Emulator (emu_radio 95, emu_rc35 88, v62 und v7).

## RC34 gegenueber RC33

- Befund Geraet (RC33, 2026-12-01): ab der dritten AA-Sitzung fehlten die Dienste 9 bis 12, weil der neue GalReceiver an derselben Adresse lag. nav_gal_start prueft jetzt die Diensttabelle (gal+0x100) und meldet alles neu an (gal_forget).
- cmedia meldete "unexpected library (104914 104bc0)": die Basisklassen-Slots zeigen auf dem Geraet auf PLT-Stubs des AA-Programms. Pruefung jetzt mit ep_slot_ok.
- radio=2: das Handy oeffnete den Radio-Kanal, schickte aber nichts. RC34 sendet nach dem Oeffnen RadioStateNotification (0x8019) mit Senderliste (mods/aa/radio.txt oder /ramdisk/sdmods/aa_radio.list) und beantwortet die v1-Anfragen. Senderwahl steht in /ramdisk/sdmods/aa_radio.req. Der VW-Tuner wird noch nicht umgeschaltet.
- Binary sha256 2d5b0ed16859eba47f7911f229958b7696a1810837e25d78cbc7ec5092312c40 (532812 Bytes), nur im Emulator geprueft (emu_radio 83, emu_rc34 88 Checks, v62 und v7).

# RC33-AA6M (Basis, unverändert übernommen)

- **Fehler in RC31/RC32 behoben:** Die Antwort "Kanal geöffnet" läuft in der VW-Bibliothek über `ChannelManager::queueOutgoing` und nicht über `MessageRouter::queueOutgoing`. RC31/RC32 haben sie deshalb nie gesehen. Folgen: Die Sicherheitsmarke wurde nie gelöscht, ab der dritten AA-Verbindung seit dem Radiostart ging nur noch die Original-Dienstliste raus (Ränder, Theme, Material You aus), und `bye=1` hat nie ByeBye gesendet. RC33 hängt zusätzlich an lib+0x11b64c (`six_cmq`). Im Log: `S channel open ch=.. -> sdr accepted`.
- **Sicherheitsnetz deckt Radio ab:** Im Rückfall (`E sdr fallback`) nimmt das Radio auch den selbst angemeldeten Radio-Dienst wieder aus der Liste (`S sdr fallback ... removed_services=1`). Auch `radio=1` allein wird jetzt gezählt.
- **Neu `cmedia=1` (carmedia.c):** meldet den Dienst "Medien vom Auto" (Service-Feld 16 car_local_media_service, leer) an und loggt alles roh nach `mods/log/cmedia.log` (`O`, `C`, `M type= len= hex=`). Antwortet nicht. Dient dazu, die unbekannten Nachrichten für USB/SD-Medien mitzuschneiden.
- Tests: emu_rc33 88 Prüfungen (v62 und v7), emu_radio 39, emu_rc30/27/26/24/23/21/20, emu_bt, emu_gps OK.

# RC32-AA6R: RC31-AA6 plus Radio-Dienst (Stufe 1)

RC32 = RC31-AA6 unverändert plus `radio.c` vom Protokoll-Thread: `radio=1` meldet den Radio-Dienst der VW-Bibliothek beim Handy an (UKW 87,5-108 MHz, RDS). Stufe 1 loggt nur nach `mods/log/radio.log`, ob das Handy den Radio-Kanal öffnet und ob es Radio v1 oder v2 spricht. Senderwahl/VW-Tuner kommt in Stufe 2. Ist im Radio-Tab nichts bedienbar oder stört es: `radio=0`. Tests: emu_radio 39, emu_rc31 65 (mit Radio-Dienst in der Dienstliste) und alle alten Emulatoren OK.

# RC31-AA6: Android-Auto-6.x-Funktionen als Module

Basis: RC30-Nav (bitgleich aus den Quellen nachgebaut, alle Logger bleiben). Neu ist `six.c`.
Jede Funktion hat einen eigenen Schalter in `mods/config/aa.cfg` (bis RC45 `mods/aa/aa.cfg`), im Gesamttest alle AN.
Log: `mods/log/aa6.log` (flach, direkt auf der Karte).
Wirkt nur mit Protokoll 6.2/1.7 (`AA_PROTO=62`), weil das Handy nach Version freischaltet.

| Funktion | Schalter | Was passiert | Im Log |
|---|---|---|---|
| Touch abbrechen | `touch=1` (2 = Loslassen statt Abbruch), `touch_to=4000` | Verliert AA den Bildschirm (VW-Popup, Kamera, Menü) während ein Finger liegt, geht der letzte Touch als CANCEL ans Handy. Zusätzlich nach 4 s ohne Touch-Ereignis bei liegendem Finger. | `T D/U`, `T C why=focus/timeout`, `F mode=` |
| Sichere Fläche / Ränder / Theme | `ui=1`, `ui_l/ui_t/ui_r/ui_b` (Pixel), `ui_theme` (0 auto, 1 hell, 2 dunkel), `ui_hide` (1 Uhr, 2 Akku, 4 Empfang) | Feld 11 AdditionalVideoConfig in jeder Videokonfiguration der Dienstliste. Standard: nur Theme automatisch (unsichtbarer Test, ob das Handy das Feld annimmt). Für eine VW-Leiste oben z. B. `ui_t=40`. | `S sdr ... vc=1`, ganze Dienstliste als `S hex` |
| Material You | `myou=3` (2 = V2, 0 = aus) | MediaSinkService Feld 9 color_scheme_support am Video-Dienst: AA nimmt die Farben vom Handy-Hintergrund. | `S sdr ... myou=1` |
| Navi-Ansagen 48 kHz | `guid48=1` | Der Ansage-Kanal wird mit 48000/16/1 statt 16000/16/1 gebaut und angemeldet, dieselbe Rate geht an den VW-Audioausgang. | `# cfg ... guid_rate=48000` |
| Akkustand + sauberes Trennen | `bye=1` | Steuernachricht 23 (BatteryStatus vom Handy) wird dekodiert und nach `/ramdisk/sdmods/aa_battery` geschrieben ("Prozent Restsekunden kritisch"). Beim Ereignis EV_SYSTEM_SHUTDOWN (VW hat es bisher nur als "not processed" geloggt) schickt das Radio ByeBye POWER_DOWN. Unbekannte Steuernachrichten erscheinen roh. | `B level=`, `U type=`, `X EV_SYSTEM_SHUTDOWN byebye=1` |

## Sicherheitsnetz
Die geänderte Dienstliste wird in `/ramdisk/sdmods/aa6_sdr` markiert. Öffnet das Handy danach keinen einzigen Kanal (Handy lehnt ab), und das zweimal hintereinander, schickt das Radio bis zum nächsten Neustart wieder die Original-Dienstliste (`E sdr fallback`). AA bleibt also nicht dauerhaft schwarz.

## Wenn etwas nicht geht
- Ansagen klingen falsch/stumm: `guid48=0`.
- AA verbindet nicht mehr: `ui=0` und `myou=0` (oder warten, das Netz schaltet nach 2 Versuchen selbst ab).
- Touch-Verhalten seltsam: `touch=0` bzw. `touch_to` auskommentieren.

## Technik (für die Doku)
- Touch: AA-GOT `InputSource::reportTouch` 0x1761b0 und `VideoSink::setVideoFocus` 0x17635c. Die lib prüft die PointerAction nicht (`populateTouchEvent` ohne `PointerAction_IsValid`), CANCEL=3 geht also raus.
- Dienstliste: lib-GOT `MessageRouter::queueOutgoing` (lib+0x11b3cc); Kanal 0, Typ 6 wird als Protobuf neu geschrieben, alles andere bleibt bytegleich.
- Steuerkanal: vptr des Controllers (GalReceiver+0xd20) zeigt auf eine Kopie der vtable mit eigenem routeMessage; die lib-vtable bleibt unverändert.
- 48 kHz: neuer Aufruf an 0x11e8c4 (Ansage-Sink-Konstruktor 0x12196c, Stream-Typ 1).
- Shutdown: neuer Aufruf an 0x1124e4 (Server::onMessage, Ereignis 0x165).
- Keine AP-Schutz-Datei berührt, nur die AndroidAuto-Variante auf der Karte.

## Tests (Host, Emulator mit echter lib)
emu_rc31 (64 Checks: Aufrufstellen, Hooks, Dienstliste bytegenau, kaputte Liste unverändert, Sicherheitsnetz, Touch-Abbruch bei Fokusverlust und per Wächter, Akku, ByeBye, 48 kHz, alles aus = kein Modul) sowie emu_rc30/27/26/25/24/23/22/21/20/19, emu_gps, emu_bt: alle OK.

## Offen
- Radio Stufe 2 (Senderwahl über VW-Tuner) und Medien USB/SD baut der Protokoll-Thread.
- Akkustand in der MFA: die Datei `/ramdisk/sdmods/aa_battery` muss noch in aacar/hmi-ext angezeigt werden.
