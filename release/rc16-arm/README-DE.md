# RC16-ARM: RC15 komplett als ARM-Code (Prüfstand)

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
