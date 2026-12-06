# AndroidAuto-Varianten (RC-Linie)

`features/aa-rc/` baut aus Quellen die gesamte Kette **OEM → RC9 → RC13 → RC19 → RC57-AA7B / RC58-AA7C** und prüft jede Stufe per SHA-256. Die OEM-`AndroidAuto` (SHA-256 `797264de…`, 482.967 B) liegt in `build-deps/oem/`.

- Die Varianten sind ARM-Blobs in C, per Patch in die Original-Datei gelinkt (`-marm`, Thumb führt zu SIGILL), mit eigenen Modulen für Fokus, Navigation, Telefon, Medien, Radio, GPS, Link, Logger und Absturzbericht.
- **RC58-AA7C (Standard):** `guidduck` wandelt nur unaufgeforderte VW-Verluste in „kurz leiser“ um (Telefon-Fix).
- **RC57-AA7B (Rückfall):** Control-Kanal-Wrapper pro AA-Sitzung (Link und Flash ab der zweiten Sitzung).
- Ältere Stufen und ihre Quellen: `rc6` bis `rc19`, `rc45`, `rc46`. Emulator-Tests (unicorn) liegen bei den Stufen.
- Der Build der Blobs braucht LLVM 18 (`clang`, `ld.lld`); die Bytes hängen von der LLVM-Version ab.

---
