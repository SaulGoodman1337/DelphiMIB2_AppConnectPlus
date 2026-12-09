# RC61-AA7F: AA-Video beim Wechsel ins VW-Menü weiterlaufen lassen (vkeep=)

Basis RC60-AA7E (alles andere unverändert). Status: **gebaut, Emulator geprüft (emu_rc61 28 neu; emu_rc60 17,
emu_rc49 16, emu_rc59 37, emu_rc57 18, emu_rc43 86, emu_rc42 50, emu_rc41 165, emu_rc50 62, emu_rc54 49, emu_rc56 16,
emu_rc26 12, emu_rc27 10 mit Lib v62 grün), nicht am Radio.** AndroidAuto.RC61-AA7F sha256
`0f65bb60bcde3818eb61b79bfca36781c9f05d1afa026f36981831ff94f04daa` (566540 B), aa.bin sha256
`d54403244aad46cc7564c5e937d8c5561111ee0310a9bd41788e4bb7de4d3b34` (83212 B). **Code-Grenze 0x14000 → 0x18000** (aa.ld, build_rc61.py): hinter 0x200000 ist nichts gemappt,
der Heap liegt unterhalb (ab 0x177000), das Code-PT_LOAD wächst nur. Keine neue Aufrufstelle, zwei neue Vtable-Einträge.
Neuer aa.cfg-Schlüssel `vkeep=` (Standard im Paket 300).

## Anlass
Daniel 08./09.12.: Beim Zurückwechseln vom VW-Menü zu AA wird das Video neu aufgebaut. Befund (RE-Repo
`docs/android-auto/aa-video-menuwechsel.md`): Die HMI meldet beim Verlassen `videoFocusNotification(2)`, die Lib
schickt dem Handy NATIVE (0x8008), das Handy stoppt den Strom 0,5–0,6 s später, erst dieser Stop baut im Radio Decoder,
Fenster und Kontext ab (playbackStop 0x1255d0 → 0x126edc). Die Rückkehr (Start, Proxy, Decoder, Fenster, SPS/PPS, IDR)
dauert typisch 0,35–0,45 s (Median 0,39 s, aa6.log aus 3 Fahrten).

## Was RC61 ändert
- `six_vfocus` (GOT-Hook VideoSink::setVideoFocus 0x17635c): mit `vkeep>0`
  - Mode 2 (VW-Menü, Kamera, Pop-up): **nicht** ans Handy. Stattdessen OEM `0x11d590(0)` = `SCREEN_PROPERTY_VISIBLE`
    0 am AA-Fenster + `screen_flush_context`. Das Handy bleibt PROJECTED und streamt weiter, der Decoder läuft weiter.
  - Mode 1 (zurück zu AA): `0x11d590(1)`, nichts ans Handy. Das Bild ist sofort aktuell.
  - Zeitgrenze: Ist das Fenster `vkeep` Sekunden versteckt, schickt `vk_tick` (im Empfangsthread, aus
    `pipeline_decode`, wie das OEM-ackFrames im selben Callback) das echte NATIVE mit dem gemerkten VideoSink. Ab da
    OEM-Verhalten; die nächste Rückkehr schickt PROJECTED wie bisher. Ohne neue Bilder läuft keine Zeitgrenze ab, das
    Handy kodiert dann aber auch nichts.
  - Zustände VK_SHOWN/HIDDEN/SENDING/NATIVE mit atomarem Tausch: eine Rückkehr während des Sendens wartet, bis das
    NATIVE draußen ist, und schickt danach PROJECTED (kein NATIVE nach PROJECTED).
  - Mode 3 und alles andere: unverändert durchgereicht. `nav_back`, Touch-Abbruch und aa_vis folgen weiter dem
    HMI-Fokus.
- `vk_session` (aus `vis_start`, jede GalReceiver-Sitzung): Zustand zurück, und ist der gespeicherte Sichtbarkeitswert
  0x1765c8 = 0, `0x11d590(1)`. 0x11ca60 wendet diesen Wert beim Anlegen des Fensters an, sonst bliebe AA nach einer
  im Menü beendeten Sitzung unsichtbar. Ein Neuaufbau innerhalb der Sitzung (Handy stoppt selbst) bleibt versteckt,
  bis die HMI wieder Mode 1 meldet.
- Messung: Vtable 0x175d10 +0x18/+0x1c (playbackStart 0x1254e4, playbackStop 0x1255d0) → `vk_pstart`/`vk_pstop`.
  aa6.log `P start`/`P ready` (vor/nach Proxy+Decoder+Fenster) und `P stop`/`P down`; Rückgabewert und Argumente
  unverändert. Zusammen mit `F` (Fokus) und `V … why=U` (erstes Bild) ergibt das die Aufteilung Handy/Radio.
- aa6.log `K vkeep hide|show|timeout|native st=<zustand> ms=<versteckt seit>`, `# cfg61 vkeep=` (nur wenn an).
- cfg.c: `K_VKEEP` (0..3600), BUF_SIZE 1456 → 1452, `sizeof(struct cfg)` bleibt 0x70c, Zustandsadressen gleich.
- six_state: 5 Felder am Ende (vk_sec, vk_st, vk_ms, vk_self, vk_unsol), Heap.

## Kosten und Grenzen
- Radio: Decoder und Anzeige laufen im VW-Menü weiter wie bei AA vorne (IVA-HD, Kopie je nach copy=), also keine
  neue Wärme-Spitze. Das VW-Menü teilt sich in dieser Zeit die CPU mit den AA-Threads.
- Handy: kodiert und sendet höchstens vkeep Sekunden weiter.
- Das Handy hält die Projektion für sichtbar, es fragt im VW-Menü keinen Videofokus an.

## Gerätetest (Daniel)
1. AA → VW-Menü → AA: Bild sofort da? aa6.log: `K vkeep hide`, `K vkeep show ms=…`, kein `P stop`.
2. 10 s im Menü bei laufender Navigation: Karte beim Zurückkommen aktuell.
3. **Rückwärtsgang mit AA vorne: Kamerabild sofort, nichts von AA darüber.**
4. Länger als vkeep im Menü: `K vkeep timeout`, danach `P stop`/`P down`; Rückkehr wie bisher (`K vkeep native`).
5. Standby/Zündung aus und wieder an, neue AA-Sitzung: AA sichtbar.
6. vkeep=0 (GEM): Verhalten wie RC60.

Test: `python3 emu_rc61.py <AndroidAuto.RC61-AA7F> aa.sym`.

# RC60-AA7E: Touch-Rundlauf messen (tlat.log)

Basis RC59-AA7D (alles andere unverändert). Status: **gebaut, Emulator geprüft (emu_rc60 17 neu; emu_rc59 37,
emu_rc57 18, emu_rc43 86, emu_rc42 50, emu_rc41 165, emu_rc50 62, emu_rc54 49, emu_rc56 16, emu_rc26 12, emu_rc27 10
mit Lib v62 grün), nicht am Radio.** AndroidAuto.RC60-AA7E sha256
`d551c73e627aee3f5fe6af3861b29c358f592ab3563b59936dffc7bc1db5f522` (565240 B), aa.bin sha256
`c37612ce75ba4d926914fd4b7fe0c200bd996695c8c50e822e392be8079b975b` (81912 B, Grenze 0x14000 = 81920 B, **nur noch 8 B
frei**: die nächste Erweiterung muss die Grenze in aa.ld/build_rc*.py anheben, hinter 0x200000 ist nichts gemappt).
Keine neue Aufrufstelle. Neuer aa.cfg-Schlüssel `tlat=` (Standard im Paket 1).

## Anlass
Touch-Latenz-Auswertung 08.12. (RE-Repo `docs/android-auto/touch-latenz-aa.md`, Hebel H0): Der Zeitstempel, den das
Handy bekommt, entsteht erst in `InputSource::reportTouch` (0x12ba38, `clock_gettime(MONOTONIC)`), also nach allen
HMI-Warteschlangen. Die HMI-Komponente `aatouch` misst den Java-Teil (DSI-Geste → `postTouchEvent`), RC60 den Teil
dahinter: vom Aufruf von reportTouch bis zum ersten Videobild, das danach am Decoder ankommt.

## Was RC60 ändert
- `tlat.c` (neu): Zustand auf dem Heap, Zeiger `cfg_state.tlat` direkt hinter `buf` (BUF_SIZE 1464 → 1456,
  `sizeof(struct cfg)` bleibt 0x70c, alle Zustandsadressen gleich).
- `six_touch` (GOT-Hook reportTouch 0x1761b0) ruft `tl_touch` vor der echten Lib-Funktion: Zeile
  `T <us> a=<action> n=<zeiger> x= y= mv=<MOVEs seit dem letzten DOWN/UP> tid=<thread>` für DOWN (0), UP (1),
  POINTER_DOWN/UP (5/6) und die erste MOVE (2) nach DOWN; weitere MOVEs werden nur gezählt. Der Zeitpunkt wird als
  ein Wort `t_arm` (`now_us()|1`) an den Decode-Thread übergeben (atomarer Tausch).
- `pipeline_decode` ruft `tl_frame`: ist `t_arm` gesetzt, wird es auf 0 getauscht und eine Zeile
  `V <us> rt=<us seit T> gap=<us seit dem Bild davor> len=<bytes>` geschrieben. `gap` ≈ `rt` heißt: das Handy hat
  zwischen Touch und diesem Bild nichts geschickt, das Bild ist sehr wahrscheinlich die Antwort; kleines `gap` heißt:
  der Strom lief ohnehin (Karte/Animation), `rt` ist dann nur eine Obergrenze. `gap=0`: noch kein Bild seit dem Anlegen
  des Zustands. T ohne Bild binnen 1 s zählt als `miss`.
- Alle 10 s mit Touches: `S <us> n=<V-Zeilen> sum=<rt-Summe us> max=<us> miss=<n>` (Mittelwert = sum/n; keine
  Division im Blob, `__aeabi_uidiv` ist nicht gelinkt).
- `tlat=1` installiert den reportTouch-Hook auch dann, wenn `touch=` und `nav_back=` aus sind (`want_touch`).
- Schreiben über den Log-Ring (logbuf.c): kein Karten-I/O im Lib- oder Decode-Thread.
- link.c: Hello-Antwort heißt jetzt `RC60-AA7E plain` (gleiche Länge; App und Dongle werten den Text nicht aus).

## Auswertung
Zusammen mit `aatouch.log` (HMI-Komponente): `q` dort = Zeit von der DSI-Geste bis `postTouchEvent` (Java), `rt` hier
= ab reportTouch bis zum Antwortbild am Decoder. Der Abschnitt `postTouchEvent` → reportTouch (AndroidAutoServices,
SAL, AA-Server-Thread) liegt zwischen beiden Uhren (beide CLOCK_MONOTONIC, aber aatouch nutzt die Java-Uhr in ms);
Decoder (6,7 ms Mittel laut profile.log) und Anzeige kommen auf `rt` obendrauf.

Test: `python3 emu_rc60.py <AndroidAuto.RC60-AA7E> aa.sym`.

# RC59-AA7D: App-Link-Antworten im Klartext (Tunnel über den Dongle OHNE MITM)

Basis RC58-AA7C (alles andere unverändert). Status: **gebaut, Emulator geprüft (emu_rc59 37 neu, mit Lib v62 und v7;
emu_rc57 18, emu_rc43 86, emu_rc42 50, emu_rc41 165, emu_rc50 62, emu_rc54 49, emu_rc56 16, emu_rc26 12, emu_rc27 10
grün), nicht am Radio.** AndroidAuto.RC59-AA7D sha256 `695cebeddcbfb2525983478e4eb955b07c53a884ddda6605816cbef15836a5fe`
(564004 B), aa.bin sha256 `c814f64943b50e950f7414a670ddb98e9dbe08c950e30be8f0d0c6a14f45d4dd` (80676 B, Grenze 0x14000 =
81920 B, noch 1244 B frei). Keine neue Aufrufstelle, keine neuen aa.cfg-Schlüssel (wirkt mit `link=1`).

## Anlass
Daniel 07.12.: aa-proxy-Patch für den Tunnel App ↔ Radio ohne MITM (Issue #75), als Rückfall hinter WLAN direkt.
Der Dongle-Patch `plain_link` (aa-proxy-rs, siehe `reverse-engineering/docs/android-auto/aa-proxy-plain-link.md`)
legt die App-Nachrichten als **unverschlüsselte** Kanal-0-Frames vor das Radio. Hin geht das schon mit RC42+ (die Lib
entschlüsselt nur Frames mit Flag 0x08, `checkFragment` lässt Klartext auf Kanal 0 zu). Zurück nicht: `link_reply`
schickte die Antworten 0x4d33 über `MessageRouter::queueOutgoing`, also TLS-verschlüsselt. Ohne MITM kann der Dongle
sie nicht lesen, das Handy bekäme eine Steuernachricht, die es nicht kennt. Dateizugriff/Flash bräuchten aber Antworten.

## Was RC59 ändert (nur link.c, six.c-Struktur)
- Text `plain=1` (0x4d32, schickt nur der Dongle-Patch, einmal je Sitzung vor allem anderen): `link_plain=1`, sofortige
  Antwort op 0, seq 0, Status 0, Daten `RC59-AA7D plain`. Wird nicht als Datei geschrieben. aalink.log:
  `P plain=1 answers=clear sent=<n>`. `plain=0` (oder ein anderer Wert) schaltet zurück.
- Solange `link_plain=1`: jede 0x4d33-Antwort über `MessageRouter::queueOutgoingUnencrypted` (lib 0x7f758, gleiches
  Prolog-Wort `e52de004` wie queueOutgoing 0x7f5d8, vor dem Aufruf geprüft; Kette 0x7f758 → PLT → 0x73d6c
  `ChannelManager::queueOutgoingUnencrypted` → `ChannelManager::queueOutgoing(.., encrypt=false)`, belegt aus
  .rel.plt 0x11a728). Fehlt das Prolog-Wort, bleibt es beim alten verschlüsselten Weg.
- `link_session` (jeder Sitzungsstart) setzt `link_plain=0`: mit MITM + Hook (der nie `plain=1` sendet) bleibt alles
  wie bei RC43..RC58 verschlüsselt.
- Ohne bekannten Router (Lib hat noch nichts gesendet) kommt keine Hello-Antwort; der Dongle schickt dann keine
  Binäranfragen (sicherer Ausfall).

## Prüfen am Radio (mit Dongle-Image plain_link, `mitm = false`, `plain_link = true`)
aalink.log: `S session`, dann `L #.. plain=1` und `P plain=1 answers=clear`, danach `L`/`B`-Zeilen der App.
Dongle `?`-Status: `pr=1`. App-Wartungsseite (Info lesen) funktioniert ohne MITM.

# RC58-AA7C: guidduck nur bei UNAUFGEFORDERTEM VW-Fokusverlust (Telefon-Ton)

Basis RC57-AA7B (alles andere unverändert). Status: **gebaut, Emulator geprüft (emu_rc56 16 inkl. 4 neue,
emu_rc57 18, emu_rc42/43/41/26/27/50/54 grün), nicht am Radio.**
AndroidAuto.RC58-AA7C sha256 `f534672c568758196572e9c97b64f3e76243a3efe8544e5280d7d21f68b73d6a` (563652 B),
aa.bin sha256 `e994603627d302a5c2c45e4cf89a542432b5b3cf8326c350d864e06ce3c45de1`. Keine neuen aa.cfg-Schlüssel.

## Anlass
Fahrt 05.12. abends (`logs/fahrt-20261205-abend/`): Anruf aus dem AA-Telefonbuch, kein Ton. media.log:
Handy-Audio auf dem Ansage-Kanal 413,0–419,2 s, 419,4 s gibt das Handy den Fokus ab (`A req=4`), 419,6 s
antwortet VW mit LOSS (`A vw=3 unsol=0`) für das beginnende Telefonat. guidduck (RC56) wandelte das wegen
der Ansage-Daten der letzten 2,5 s in CAN_DUCK um (`A focus=3 unsol=0 sent=4`). Gleich danach baute die
Freisprech-Sprachverbindung zweimal für ~1 s auf und brach ab. Am 04.12. (ohne guidduck) lief ein
Gespräch 6:45 min normal.

## Was RC58 ändert
`focus.c af_set`: umgewandelt wird nur noch ein **unaufgeforderter** Verlust (`unsol=1`). Das ist genau der
Spotify-Fall (alle geloggten Pausen folgten auf `A vw=3 unsol=1`). Eine Antwort auf eine eigene Anfrage des
Handys (`unsol=0`, z. B. Fokus-Abgabe vor dem Anruf) geht unverändert ans Handy. media.log zeigt dann
`A focus=3 unsol=0 sent=3`.

## Prüfen
Anruf aus dem Telefonbuch: Ton da, media.log beim Gesprächsbeginn `sent=3`. Navi-Ansage über Spotify:
weiterhin `unsol=1 … sent=4`, Musik läuft leise weiter.

# RC57-AA7B: Control-Kanal-Wrapper pro AA-Sitzung (Link/Flash ab Sitzung 2)

Basis RC56-AA7A (alles von RC56 unverändert, auch guidduck/dpi/par/vim). Status: **gebaut, Emulator geprüft
(emu_rc57 18, emu_rc42 50 angepasst, emu_rc20..56 wie bei RC56 grün), nicht am Radio.**
AndroidAuto.RC57-AA7B sha256 `20993ee614791da5a81d9464c979f5fb739b5334c34fcb6793b2b5342b687a18` (563636 B),
aa.bin sha256 `869a4c1ffee6fa56bb19e1a47e5500dd754ed217e6e9956aa0a95e5fa54da357`. Keine neue Aufrufstelle,
keine neuen aa.cfg-Schlüssel.

## Anlass
Fahrt 05.12.2026 (`docs/fahrt-20261205-auswertung.md`): Flash über den App-Tunnel schlug fehl (Hook btx=8 brx=0,
kein aalink.log), ab 17:05 kamen 2114x „Sending unexpected message on channel 0“, Handy-Akku (Typ 23) und
U-Zeilen fehlten ab der zweiten AA-Sitzung.

## Ursache (bewiesen aus den Zählern im aa6.log/aatrace.log)
Der Controller (Steuerkanal 0) liegt im GalReceiver bei +0xd20. Der GalReceiver wird **pro AA-Sitzung neu
gebaut** (im Log gal 0x1ce048 -> 0x1ce150), der Controller damit auch, mit der originalen Lib-vtable.
RC31..RC56 setzten den vtable-Wrapper (`six_route`) aber nur **einmal pro Prozess** (erste Sitzung). Ab
Sitzung 2 gingen 0x4d32/0x4d34 (App-Link), Typ 23 (Akku) und alle unbekannten Typen direkt an die Lib. Die
Lib kennt sie nicht, antwortet -253 und der MessageRouter loggt „unexpected message on channel 0“. Der
Tunnel-Hook schickt also (btx=8), das Radio antwortet nie (brx=0). Zusätzlich zeigte `s->ctl` beim Beenden
auf den alten Controller (ByeBye las dort).

## Was RC57 macht
- `nav.c`: `nav_gal_start` ruft nach `six_gal` jetzt `six_ctl(c, gal)` bei **jedem** GalReceiver::start.
- `six.c six_ctl`: Steht am Controller die Lib-vptr (lib+LIB_SIX_CTL_VPTR), wird sie auf die eigene
  Kopie `ctl_vt` umgestellt, `s->ctl` aktualisiert, `ctl_n` hochgezählt und im aa6.log
  `R ctl rewrap n=<Anzahl> gal=<adr> ctl=<adr>` geschrieben. Ist schon gewickelt (erste Sitzung über
  six_gal), nur `s->ctl` setzen. Fremde vptr: nichts anfassen, `E ctl vptr=… (expected …)` loggen,
  Wrapper für diese Sitzung aus (kein Absturzrisiko).
- `link.c link_session` (nur mit link=1): aalink.log wird jetzt schon beim Sitzungsstart geöffnet und
  bekommt `S session control wrapper=1 rewraps=<n>`. Damit sieht man auf der Karte sofort, ob der
  Wrapper in jeder Sitzung saß, auch wenn die App nichts schickt. Die Lib-vtable bleibt unverändert.

## Prüfen nach der Fahrt
- aalink.log: pro AA-Sitzung eine `S session`-Zeile, ab Sitzung 2 `rewraps>=1`.
- aa6.log: `R ctl rewrap n=1` bei der zweiten Sitzung, kein `E ctl vptr`.
- Kein „Sending unexpected message on channel 0“ mehr im slog, Handy-Akku-Zeilen `B` auch ab Sitzung 2.
- App-Flash/Tunnel: Hook zeigt brx>0.

## Einstellungen
Keine neuen. RC57 wird Standard, RC56 bleibt Fallback (gleiche aa.cfg).

# RC56-AA7A: Navi-Ansage macht Musik nur leiser statt Pause (guidduck=)

Basis RC55-AA6Z (alles von RC55 unverändert, auch dpi/par/vim). Status: **gebaut, Emulator geprüft
(emu_rc56 13, emu_rc26 12, emu_rc27 10, emu_rc25 12, emu_rc37..54, radio/bt/gps alle grün), nicht am Radio.**
AndroidAuto.RC56-AA7A sha256 `c0accecbbc179b3c4905b9bf43376ad4755791093ad5c2fa68fce8e0be7544c6`, aa.bin sha256 `3c615356…`. Keine neue Aufrufstelle.

## Anlass
Daniel (05.12.): „Lassen sich Navi-Ansagen mit Spotify mischen? Es nervt, dass Spotify immer stoppt“, auf
Nachfrage: „Ja, Spotify wird gestoppt“ (also echte Pause). Analyse: `docs/analysis/navi-ansagen-spotify-mischen.md`.

## Was RC56 macht
- **Ansage-Erkennung:** Der Daten-Callback des Guidance-Sinks (vtable 0x175de4, seit RC25 `rx_guid_data`)
  ruft zusätzlich `gd_mark`: Zeitstempel der letzten Ansage-Daten in `cfg_state.gd_last`. Jede neue Ansage
  (erste Daten nach > 1,5 s Pause) steht im media.log als `G on n=<Nr> gap_ms~<Abstand>` und im
  Ereignisring als `G`. Danach laufen rx_prio und der OEM-Callback 0x128b84 unverändert.
- **guidduck=1:** Meldet VW AA während einer Ansage (Ansage-Daten in den letzten 2,5 s) einen Verlust (3)
  oder kurzen Verlust (5), schickt `af_set` dem Handy stattdessen LOSS_TRANSIENT_CAN_DUCK (4). Android-Apps
  (Spotify) spielen dann leiser weiter, statt zu pausieren. media.log zeigt das als `A focus=3 … sent=4`.
  Außerhalb von Ansagen gilt unverändert afocus (RC26/RC27).
- Grenze: Nimmt man genau während einer Ansage die Quelle weg (z. B. UKW antippen), läuft Spotify leise
  weiter, bis VW wieder Fokus meldet. Selten, im Log an `sent=4` ohne folgendes GAIN erkennbar.

## Umsetzung
- `cfg.c`: Schlüssel `guidduck` (0/1) nach `par`, Felder `gd_last`, `gd_n` direkt nach `buf`;
  `BUF_SIZE` 1476 → 1464, `struct cfg` bleibt 0x70c (static assert).
- `crash.c`: `rx_guid_data` als eigener naked-Wrapper (gd_mark, rx_prio, dann bx 0x128b84).
- `focus.c`: `gd_mark`, `gd_active`, Ducking-Zweig in `af_set`. Keine Division (Blob hat kein
  __aeabi_uidiv), gap_ms ist `µs >> 10` (≈ ms).

## Einstellungen
aa.cfg (gesamttest, neue Funktion an): `guidduck=1`. GEM „AA Einstellungen > AA Audio und Logger“:
„Navi-Ansage: Musik leiser statt Pause guidduck (RC56)“ aus/0/1 (`menu_rc56.py` auf menu.sh mit RC55-Stand).

## Was am Radio zu prüfen ist
1. Spotify an, Zielführung starten: bei jeder Ansage bleibt Spotify an (leiser oder kurz still), kein Pause-Symbol.
2. media.log: pro Ansage `G on n=..`; wenn VW dabei Fokus meldet, `A vw=3 …` und `A focus=3 … sent=4`.
3. Pausiert Spotify trotzdem und steht **keine** `A vw=`-Zeile neben der `G`-Zeile, kommt die Pause nicht
   vom Radio-Fokus → Logs schicken (dann Handy-Seite/Spotify-Einstellung prüfen).

Bauen: `sh build_blob.sh`, dann `python3 build_rc56.py AndroidAuto.RC19-ZeroCopy <Ordner>`.
Test: `python3 emu_rc56.py <AndroidAuto.RC56-AA7A> libautoreceiver.so.1`.

---

# RC55-AA6Z: Tastatur-Fix per Pixel-Seitenverhältnis (par=) + dpi 130

Basis RC54-AA6Y (alles von RC54 unverändert, auch vim=). Neu: Schlüssel `par=` in `cfg.c`. Keine neue
Aufrufstelle, kein neuer Thread, kein neuer Zustand. Status: **gebaut, statisch geprüft, nicht am Radio.**

## Anlass
Daniel (05.12.): Tastatur bei dpi 110 zu schmal, dpi 130 allein macht AA zu groß. „Fix das dpi Problem
irgendwie“, „Bau direkt was“. Ursache und Rechnung: `docs/aa-tastatur-skalierung.md`.

Kurz: Gboard nimmt ab smallest width 600 dp sein Tablet-Layout (schmaler Tastenblock). Die Höhe in dp ist
480 × 160 / dpi. Sie muss unter 600 dp, also dpi > 128. Ohne Verzerrung bedeutet das zwangsläufig
„alles so groß wie dpi 130“, weil das Panel nur 480 Pixel hoch ist. RC55 entkoppelt Breite und Höhe:

- `dpi=130`: Höhe 591 dp, Gboard nimmt das Telefon-Layout über die volle Breite.
- `par=11800` (pixelAspectRatioE4): Das Handy rechnet mit Pixeln, die 1,18-mal so breit wie hoch sind, und
  legt deshalb waagerecht 1,18-mal mehr dp an. Die Breite liegt bei etwa 1160 dp wie heute bei dpi 110.
  Folge: Elemente sind so breit wie bei dpi 110 und nur in der Höhe ca. 18 % größer (Schrift etwas schmaler).

## Umsetzung
`cfg_video` (Hook auf `VideoSink::addSupportedConfiguration`, Aufruf 0x125010) bekommt das OEM-Argument
`aspect` schon übergeben. Der OEM-Code setzt es fest auf 10000 (`movw r3, #0x2710` bei 0x124fa4,
Stack-Argument `[sp+0xc]`). RC55 ersetzt es durch `par`, wenn der Schlüssel gesetzt ist (5000..20000).

- `K_PAR` ist der letzte Zahlen-Schlüssel vor `K_STR0`, „par“ steht in `keys[]` direkt nach „vim“.
- `BUF_SIZE` 1480 → 1476, damit `struct cfg` gleich groß bleibt (0x70c). Geprüft: `offsetof(vim)` = 0x6d0
  in RC54 und RC55.
- Disassembly `cfg_video` (aa.bin sha 1cc22545): `ldr r0,[r0,#0xcc]` (= num[50] = K_PAR), `cmp r0,#0`,
  `movne r4,r0`, `str r4,[sp,#0xc]` → 4. Stack-Argument von addSupportedConfiguration = aspect.

## Einstellungen
aa.cfg (gesamttest-Standard, neue Funktion an): `dpi=130`, `par=11800`.
GEM „AA Einstellungen > AA Bild und Leistung“: DPI (neu auch 125/135), „Pixel-Seitenverhaeltnis par“
(8500, 10000, 10900, 11800, Standard = aus) und „Tastatur breit setzen (RC55: dpi 130, par 11800)“.
Zurück zum alten Bild: DPI 110 und par „Standard“ (oder `menu.sh kbd off`).

## Was am Radio zu prüfen ist
1. Maps-Suche öffnen: keine Taste „Tastatur ausblenden“, keine `!`/`?`-Tasten, Tasten über die volle Breite.
2. Kreise (Profilbild, runde Knöpfe) rund? Wenn alles **breiter** gezogen statt schmaler aussieht, legt das
   Handy par andersherum aus → par 8500 probieren.
3. Touch trifft (Tasten am linken/rechten Rand antippen). Das Handy rechnet par selbst in die Touch-Umrechnung
   ein (DHU-Option `pixelaspectratio`); am Radio ändert sich an Touch nichts.
4. Wirkt par gar nicht (Bild wie bei dpi 130 ohne par), ignoriert das Handy das Feld. Dann bleibt nur
   dpi 125-130 als Kompromiss.

## Build
`sh build_blob.sh` (aa.bin sha 1cc22545f90b3a0d3d723f2acb6b3d6eecaa3a10953951e5cfa4174e19e5cf1e), dann
`python3 build_rc55.py AndroidAuto.RC19-ZeroCopy <out>` → AndroidAuto.RC55-AA6Z
sha 9bb01e0ed2ccff1c747e5c59c253a8a04d81ca9eafe193dc370c2c65d759ab54, 562676 Byte.
GEM: `python3 menu_rc55.py menu.sh` nach menu_rc54.py.

AP-Schutz: keine Systemdatei berührt. Wie alle RCs läuft die Variante aus `mods/bin/aa` per Overlay.
Emulator-Suite nicht gelaufen (libautoreceiver.so.1 lag in diesem Container nicht vor). Die Änderung
betrifft nur einen Wert in einem schon gehookten Aufruf.
