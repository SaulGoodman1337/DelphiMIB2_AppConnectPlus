# RC19-ZeroCopy: RC18 plus copy=4 (Prüfstand)

Status: **Prüfstand-Kandidat, nicht am Gerät getestet, kein Release.** Ohne `copy=4` verhält sich RC19 wie RC18. Datei `AndroidAuto.RC19-ZeroCopy`, Schalter `mods/AA_RC19`.

**Idee:** Der Decoder schreibt jedes Bild in einen von zwei MCP-Ausgabepuffern (`out1`/`out2`, NV12, Stride = Breite, UV direkt hinter Y). Bisher kopierte die Renderfunktion das Bild in einen Screen-Puffer (2,1 ms mit `copy=3`). Mit `copy=4` werden die beiden Decoder-Puffer selbst als Fensterpuffer an Screen gehängt (`screen_attach_window_buffers`). Der Decode-Thread zeigt das fertige Bild direkt mit `screen_post_window` an, ohne Kopie und ohne Render-Thread. Während ein Puffer angezeigt wird, dekodiert der Decoder in den anderen.

**Ablauf beim ersten Bild einer Sitzung:** libscreen-Basis aus dem GOT-Eintrag von `screen_create_context` bestimmen und gegen `screen_create_window` sowie die ersten Befehle jeder benutzten Funktion prüfen (libscreen.so.1 aus EXTBIN, SHA-256 b553a3fa…1c1e). Dann Fensterpuffer abbauen, zwei Screen-Puffer anlegen (800×480, NV12, Stride 800, 576000 Byte, Ebenen-Offsets 0/384000/384001, physisch zusammenhängend, Zeiger auf `out1`/`out2`) und anhängen. Schlägt ein Schritt fehl, bekommt das Fenster wieder normale Puffer und es gilt `copy=3`. Vor dem Abbau des Decoders (Sitzungsende) bekommt das Fenster wieder normale Puffer, die nächste Sitzung versucht es erneut.

**Log** (`profile=1`): Zeile `# zc state=… step=… lib=… buf=…`. `state=1` heißt Zero-Copy aktiv, `-1` Rückfall. `step`: 0 ok, 1 libscreen passt nicht, 2 kein Fenster, 3 Decoder-Puffer zu klein, 4 Fensterpuffer nicht abbaubar, 5 Puffer nicht anlegbar, 6 Eigenschaft abgelehnt, 7 Anhängen abgelehnt, 8 Anzeigen fehlgeschlagen. Bei aktivem Zero-Copy ist `cpy=0`, `ren` ist nur noch `screen_post_window`.

**Risiken:** Ob der Screen-Server Decoder-Speicher (ungecacht, über `mmap_device_memory` gemappt) annimmt, ist nur durch den Gerätetest zu klären. Möglich sind: sauberer Rückfall (step 5–7), ein falsches oder schwarzes Bild (dann `copy=3` setzen) oder im schlimmsten Fall ein Absturz der Bildschirmausgabe, der einen Radio-Neustart braucht. Nichts davon ist persistent. Mit `vsync=0` kann theoretisch ein halb dekodiertes Bild aufblitzen, weil nur zwei Puffer existieren.

**Prüfungen (30.11.2026, nur Host):** `test_build_rc19.py <RC13>`: 8 Tests OK (inkl. `test_no_thumb`). `emu_rc19.py` mit nachgebildetem libscreen hinter dem GOT: Anhängen mit allen Eigenschaften, abwechselndes Anzeigen von `out1`/`out2` ohne Render-Aufruf, Rückfall bei abgelehntem Anhängen, fehlendem libscreen und zu kleinen Puffern, Rückbau beim Sitzungsende. `copy=4` ohne Zero-Copy kopiert wie `copy=3`.

## RC18-Stream (Vorgänger): RC17 plus Videostrom-Analyse im Profil

Status: **Prüfstand-Kandidat, nicht am Gerät getestet, kein Release.** Mit `profile=0` verhält sich RC18 wie RC17. Datei `AndroidAuto.RC18-Stream`, Schalter `mods/AA_RC18`. Neue Schlüssel gibt es nicht.

**Warum:** Wir wollen sehen, wie das Telefon den H.264-Strom kodiert (Profil, Level, Auflösung, Bildtypen, Größe der Schlüsselbilder), statt zu raten. Die Bitrate stand schon in `kB` (KB pro Sekunde).

**Profil v4** (bei `profile=1`): Jede Sekundenzeile bekommt am Ende

| Spalte | Bedeutung |
|---|---|
| `I` `P` `B` | Anzahl Bilder je Typ (aus dem ersten Slice jedes Videopakets) |
| `idr` | davon IDR-Bilder (Neueinstieg, kommt mit SPS/PPS) |
| `kBI` | KB, die auf I-Bilder entfallen |
| `fmax` | größtes Videopaket der Sekunde in Byte |
| `nos` | Pakete ohne Slice (z. B. nur SPS/PPS, oder kein Annex-B-Format) |

Sobald das Telefon ein neues oder geändertes SPS schickt, steht darunter eine Zeile `# sps profile=… cs=… level=… coded=BxH shown=BxH chroma=… frame_mbs=… refs=… poc=… vui=…`. Profil 66 heißt Baseline (`cs=192` Constrained Baseline), 77 Main, 100 High. Level 31 bedeutet 3.1. `coded` ist die Makroblock-Größe, `shown` die Größe nach dem Beschnitt.

**Technik:** Der Decode-Thread läuft pro Paket die Annex-B-Startcodes bis zum ersten Slice ab und liest nur wenige Bytes. Das dauert bei normalen Paketen deutlich unter 0,1 ms. Die SPS-Auswertung beachtet Emulation-Prevention-Bytes, High-Profile-Felder und Skalierungsmatrizen. Neuer Zustand `stream` (0x5c Byte) bei 0x176fa4 bis zum Seitenende, `p_memsz` des RW-Segments wächst entsprechend (gleiche Seite). Code 13,2 KB (Grenze 16 KB), weiterhin nur ARM.

**Prüfungen (30.11.2026, nur Host):** `test_build_rc18.py <RC13>`: 8 Tests OK (inkl. `test_no_thumb`). `emu_rc18.py` speist zwei echte x264-Ströme ein (`testdata/`, mit ffmpeg erzeugt): Baseline 800×480 (I=2 P=6 idr=2, Level 31) und High 1920×1080 mit B-Bildern (I=1 P=3 B=2, coded 1920×1088, shown 1920×1080). Die Werte stimmen mit ffprobe überein. Dazu 70 zufällige und abgeschnittene Pakete ohne Absturz.

## RC17-Latency (Vorgänger): RC16 plus Latenz-Schalter

> **Gerätebefund 30.11.2026:** Mit `vsync=0 buffers=3 prio=21 copy=3` alles angenommen (rc=0), kein Tearing, `ren` 2,1 ms statt 15–17 ms, `lat` etwa 9 ms pro Bild. Seitdem Standard im offiziellen SD-Image.

Ohne die neuen Schlüssel verhält sich RC17 wie RC16 (alles ARM-Code). Datei `AndroidAuto.RC17-Latency`, Schalter `mods/AA_RC17`.

**Warum:** Laut Profil (RC14/RC15) braucht ein Bild etwa 6,7 ms Dekodieren, 2,1 ms Kopie (`copy=3`) und 15–17 ms `ren`. Den größten Teil von `ren` verbringt `screen_post_window` mit Warten auf den Bildwechsel. Dort sitzt die Latenz, nicht in der Kopie.

**Neue Schlüssel in `aa.cfg`** (auskommentiert = OEM-Verhalten):

| Schlüssel | Werte | Wirkung |
|---|---|---|
| `vsync` | `1` / `0` | Setzt `SCREEN_PROPERTY_SWAP_INTERVAL` am AA-Fenster. `0` zeigt ein Bild sofort statt am nächsten Bildwechsel (spart bis zu 16 ms, kann Tearing zeigen). Den Wert 45 haben wir aus der QNX-Aufzählung abgeleitet, weil das OEM-Binary ihn nie setzt. |
| `buffers` | `2` / `3` | Anzahl Fensterpuffer bei `screen_create_window_buffers` (OEM 2). Lehnt Screen 3 ab, wird mit 2 wiederholt. |
| `prio` | `10`..`30` | Render-Thread mit `SCHED_RR` und dieser Priorität. Schlägt das fehl, startet er wie bisher. |

**Profil v3:** Neue Spalte `lat=sum/max`: Zeit vom Eingang des Videopakets bis zum Ende von `screen_post_window`, also die Latenz im Radio. Nach dem Kopf steht eine Zeile `# cfg copy=… vsync=… buffers=… prio=… -> win=… vsync_rc=… prio_rc=…`. Darin bedeutet `vsync=-1` „nicht gesetzt“, und ein `*_rc` ungleich 0 heißt, dass Screen bzw. pthread den Wunsch abgelehnt hat.

**Kein Zero-Copy, keine Bitrate:** Der Decoder (`VP_Decode`) schreibt nur in eigene, über MCP gemappte Puffer. Direkt in den Screen-Puffer dekodieren ginge nur, wenn wir diese Puffer in Screen importieren, und das würde höchstens die 2,1 ms der Kopie sparen. Die Bitrate legt das Telefon fest, das AA-Protokoll hat dafür kein Feld.

**Testvorschlag:** `profile=1`, `copy=3`. Erst ohne die neuen Schlüssel fahren (Vergleichswert `lat`), dann `vsync=0`, dann `vsync=0` + `buffers=3`, dann zusätzlich `prio=21`. Auf Tearing (waagrechte Risse bei schnellem Scrollen) achten.

**Prüfungen (30.11.2026, nur Host):** `test_build_rc17.py <RC13>`: 8 Tests OK (inkl. `test_no_thumb`). `emu_rc17.py` prüft Fenster-Hook (Standard, 3 Puffer + vsync=0, Rückfall auf 2), `prio=21`, Profil v3. `emu_render.py`: echte Renderfunktion mit `copy=0..3`.

## RC16-ARM (Vorgänger): RC15 komplett als ARM-Code

> **RC16 (30.11.2026) ersetzt RC15.** Gerätebefund RC15: `copy=1` lief 69 s stabil, `copy=3` (NEON vorhanden, 2,1 ms pro Bild statt 3,8 ms) lief 96 s und starb dann bei vielen Touch-Eingaben: `run fault … tid 10 signal 4 code 1 ip 0x20170c`. Das ist `try_lock` im Nav-Trace, ein Thumb-2-`clz` direkt nach `ldrex/strex`, also nicht die Kopie. Zusammen mit RC11 (Thumb-Thread-Einsprünge) und RC14 (Thumb-`ldm`) ergibt sich das Muster: **QNX setzt einen unterbrochenen Thread, der gerade Thumb-Code ausführt, gelegentlich im ARM-Zustand fort** (SIGILL). Das Risiko wächst mit der Zeit, die in Thumb-Code verbracht wird. Diese Erklärung ist abgeleitet, nicht im Kernel nachgewiesen.
>
> RC16 übersetzt deshalb den gesamten Code mit `-marm`, ohne eine einzige Thumb-Funktion (10,1 KB statt 7,5 KB, Grenze jetzt 16 KB). Alle umgebogenen Aufrufe sind jetzt `bl` statt `blx`. Sonst ist alles wie RC15. Neuer Test `test_no_thumb` prüft, dass das ELF keine Thumb-Funktion und kein `$t`-Mapping enthält. `test_build_rc16.py <RC13>`: 8 Tests OK. Datei: `AndroidAuto.RC16-ARM`, Schalter `mods/AA_RC16`.

## RC15-FastCopy (Vorgänger): RC14 mit ARM-Kopierschleife + Logs ohne festen Kartenpfad (Prüfstand)

> **RC15 (30.11.2026) ersetzt RC14.** Gerätebefund RC14: `copy=0` läuft stabil, `copy=1/2/3` sterben nach wenigen Bildern. `sloginfo`: `run fault … signal 4 code 1 ip 0x2007be`, das ist das Thumb-2-`ldm` der Kopierschleife, das vorher schon mehrfach geklappt hatte. Lesart: Eine Ausnahme beim Zugriff auf Decoder- oder Bildschirmpuffer wird vom QNX-Kernel nur für ARM-Befehle sauber behandelt, die libc-`memcpy` ist ARM. RC15 übersetzt deshalb `copy_blocks` als ARM (`target("arm")`). Ob das reicht, zeigt erst der Gerätetest. NEON (`copy=3`) bleibt ungeklärt.
>
> **Logs ohne `/sdc1`:** Ein `*_log`-Wert mit führendem `/` wird unverändert genutzt (die RAM-Kopie des Overlays enthält absolute Pfade). Sonst ist der Wert, bzw. der Standardname `profile.log`/`nav.log`/`phone.log`, ein Dateiname in `<Karte>/mods/log/`. `<Karte>` steht in `/ramdisk/sdmods/card` (schreibt `boot.sh`, Starter v6). Fehlt die Datei, werden `/sdc1`, `/sdc2` und `/sdc0` probiert. Geöffnet wird nur, wo `mods/log` existiert. Die Config wird aus der RAM-Kopie gelesen, sonst aus `mods/aa/aa.cfg` auf `/sdc1`, `/sdc2` oder `/sdc0`.
>
> **Messung RC14 `copy=0` (credits=4, 58–59 fps):** `cpy` liegt bei 3,8 ms pro Bild, `ren` bei 15–16 ms. Der größte Teil von `ren` ist also `screen_post_window`, das vermutlich auf den Bildwechsel wartet (60 Hz = 16,7 ms). Eine schnellere Kopie spart höchstens 2–3 ms Latenz pro Bild, mehr fps bringt sie nicht.
>
> Prüfungen RC15: `emu_rc16.py` (wie RC14, plus Logpfade mit und ohne Kartendatei) und neu `emu_render.py`, das die echte OEM-Renderfunktion samt Kopier-Hook für `copy=0..3` ausführt. `test_build_rc16.py <RC13>`: 7 Tests OK. Datei: `AndroidAuto.RC15-FastCopy`, Schalter `mods/AA_RC15`.

## RC14-FastCopy (Vorgänger)

Status: **Prüfstand-Kandidat, nicht am Gerät getestet, kein Release.** Mit `copy=0` (Standard) verhält sich RC14 wie RC13-PhoneTrace. Basis ist das RC13-Binary und der RC13-Quellstand des Phone-Threads (Commit 4f75d2d, `release/rc11-phonetrace`). Nav- und Telefon-Trace sind unverändert, siehe dort.

## Warum
Profile vom Gerät (RC12, 30.11.2026, nur Sekunden mit Bildbewegung):

| | credits=1 | credits=4 |
|---|---|---|
| Bilder/s | 42 | 55 (oft 60) |
| `wait` pro Bild | 0,1 ms | 4,6 ms |
| Anzeige ausgelastet (`ren`) | 52 % | 85–100 % |
| Dekodieren pro Bild | 6,7 ms | 6,7 ms |

Bei credits ≥ 4 ist die Anzeige der Engpass: 12–15 ms pro Bild, fast alles für das Kopieren von 576000 Byte (NV12 800×480) aus dem Decoderpuffer in den Bildschirmpuffer.

## Neu in RC14
- **`copy=` in `aa.cfg`:** 0 = Original-`memcpy` (Standard), 1 = `ldm/stm` 32-Byte-Blöcke, 2 = `ldm/stm` 64-Byte-Blöcke mit `pld`, 3 = NEON `vld1/vst1` 64-Byte-Blöcke. Ob der Prozessor NEON hat, ist nicht belegt (der OEM-Code nutzt nur VFP). Ohne NEON stirbt AA bei `copy=3` mit SIGILL (Exit 132), dann wieder 0..2 eintragen. Nicht ausgerichtete Puffer und der Rest unter einer Blockgröße gehen immer über das Original-`memcpy`.
- **Profil v2:** neue Spalte `cpy=Summe/Maximum` (nur die Kopie, Teil von `ren`) und am Zeilenende `c=` (aktiver Kopiermodus).
  ```
  # aa-profile v2: s n np kB dec=sum/max wait=sum/max ren=sum/max cpy=sum/max gap=max (us) c=copy mode
  12 n=60 np=0 kB=640 dec=400000/8000 wait=300000/10000 ren=950000/17000 cpy=880000/16000 gap=21000 c=0
  ```
- **`gap` korrigiert:** zeigt jetzt den größten Abstand zwischen zwei Datenpaketen. Bisher war es die Summe, also immer etwa 1 s.
- **`aa.cfg`-Vorlage gekürzt (1,3 KB):** AA liest nur die ersten 1787 Byte. Die RC13-Vorlage war 2,3 KB lang, deshalb wurde ab `phonetrace=` und bei der Kennung alles ignoriert. Neuer Test prüft die Länge.
- Logs wie RC13 im Logverzeichnis: `/sdc1/mods/log/profile.log`, `nav.log`, `phone.log`. Den Ordner legt das SD-Overlay an.

## Testablauf
1. `profile=1`, `credits=4`, `copy=0`: AA starten, eine Minute mit Bewegung (Karte scrollen).
2. Dasselbe mit `copy=1`, `copy=2`, zuletzt `copy=3`. Jeder Lauf bekommt eine eigene Kopfzeile im Log, `c=` zeigt den Modus.
3. `cpy` pro Bild (Summe / n) vergleichen. Wird keine Variante deutlich schneller, bremst der Speicher selbst (nicht gecachter Decoderpuffer). Dann ist der nächste Schritt, die Kopie zu vermeiden oder den Puffer gecacht abzubilden.

## Technik
- Neuer Sprung: `bl memcpy` (PLT 0x104944) bei 0x11d498 in der OEM-Renderfunktion 0x11d36c wird zu `blx copy_hook` (Thumb). Einziger Aufrufer der Renderfunktion ist unsere Pipeline (der alte OEM-Aufruf 0x126db4 liegt im UDF-Bereich).
- Code-Segment bei 0x200000 ersetzt, alle umgebogenen Aufrufe auf die neuen Adressen (alt: `rc13.sym`). Zustands-Layout unverändert: `prof_state` bleibt 0xd4 Byte (Logzeilenpuffer 128 → 116), `struct cfg` bleibt 0x74c (Puffer 1792 → 1788 für den Schlüssel `copy`).
- `phone_trace.c` liegt als Kopie im Ordner (vorher `../../features/...` vom Phone-Branch), damit der Ordner allein baut.
- Keine neuen Importe, keine anderen Bytes geändert. AP-Schutz unberührt: nur `AndroidAuto` ändert sich.

## Prüfungen (30.11.2026, nur Host)
- `emu_rc16.py` im echten RC14-Binary (Unicorn, NEON aktiviert): `copy=0..3` jeweils ausgerichtet, versetzt und kürzer als ein Block, Bytes exakt, Ränder unberührt, Rückgabe = Ziel, Original-`memcpy` bekommt nur den Rest. Decode-Aufrufer mit zwei Slots, Flush-Hook, Thread-Einsprünge ARM, Profil-v2-Zeile mit `cpy` und `gap` als Maximum, ohne Config keine Uhr-Aufrufe.
- `test_build_rc16.py <RC13>`: 7 Tests OK (Layout, nur erwartete Bytes, Aufrufe, Vorlagenlänge, falsche Eingabe, Blob reproduzierbar, Emulation). Mit `libautoreceiver.so.1` als zweitem Argument laufen zusätzlich `emu_rc10.py`/`emu_rc11.py` (Nav/Telefon, hier nicht ausgeführt, Code unverändert).

## Bauen
```sh
sh build_blob.sh                                                # aa.bin, aa.sym
python3 build_rc16.py /pfad/AndroidAuto.RC13-PhoneTrace out/    # out/AndroidAuto.RC14-FastCopy
python3 test_build_rc16.py /pfad/AndroidAuto.RC13-PhoneTrace
```
