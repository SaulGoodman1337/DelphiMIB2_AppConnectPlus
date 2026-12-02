# QNX SDP 6.5.0 – Toolchain-Check und ABI-Vergleich (Issue #8)

Stand 30.11.2026. Nur statische Offline-Analyse auf dem Entwicklungsrechner des Eigentümers. Keine Zielgeräteausführung, keine Verbindung zum Radio, keine Änderung an ISO, Firmware-Images oder Schutzmechanismen (AP Protection, Signaturen, Hashlisten unberührt). Keine SDK- oder OEM-Dateien eingecheckt.

## Ergebnis in Kürze

* Die vorhandene ISO ist **QNX SDP 6.5.0 GA, Build 201007091524** (kein SP1). Sie enthält die Win32-Host-Toolchain GCC 4.4.2 / GNU Binutils 2.19.1 und den armle-v7-Sysroot.
* Die OEM-Binaries (AndroidAuto, CarPlay, libautoreceiver, libScreenStream, libscreen) wurden laut `.comment` ausnahmslos mit **GCC 4.4.2** gebaut, ARM ELF32 LE, EABI5, softfp (keine VFP-Registerargumente), wchar_t 4, enum int. Das deckt sich mit dem SDK-Profil `gcc_ntoarmv7le`.
* Die OEM-Kopien von `libcpp.so.4` und `libstdc++.so.6` in EXTBIN sind **byte-identisch** mit den Dateien dieses SDK. Starkes Indiz, dass die OEM-C++-Runtime aus genau dieser SDK-Linie stammt.
* Alle C-/C++-Runtime-Importe der OEM-Binaries (std::, __cxa, __aeabi, libc, libm) werden von den SDK-Bibliotheken libc.so.3, libm.so.2, libcpp-ne.so.4 bzw. libcpp.so.4 exportiert. Offen bleiben nur Importe aus OEM-/BSP-Bibliotheken (SAL, DTS, libscreen, OpenSSL 1.0, AirPlay, AOA).
* Cross-Compile-Probes (C: `clock_probe`, `test_ap_trace`; C++ cpp-ne: `qnx_cpp_probe`) bauen und bestehen den ELF-/Loader-/NEEDED-Gate.
* **Buildweg (Eigentümerentscheidung 30.11.2026):** Gebaut wird mit dem GNU-Treiber `ntoarmv7-gcc` aus diesem SDK über `tools/qnx_cc.py`, mit den Flags aus `gcc_ntoarmv7le*.conf`. `qcc` verweigert ohne Lizenzschlüssel (`license check failed`) und ist nicht erforderlich; Compiler, Assembler, Linker, Header und Bibliotheken sind dieselben Dateien. Ein qcc-Vergleichsbuild bleibt optional, falls später ein Lizenzschlüssel installiert wird.

## ISO-Identität

| Objekt | Größe | SHA-256 |
|---|---|---|
| `qnxsdp-6.5.0-201007091524-dvd.iso` | 3.839.135.744 | `030b3e69f136adab9ca1c6deaa645c28d2b3cd347ea37e12f803055b9dfa3081` |
| `qnx_win32_setup.jar` (aus ISO) | 748.688.543 | `2d3cae38f7eeec6c22bee2782be9f798e586b31311202c165b243f444f9354fc` |

ISO 9660, erstellt 2010-07-10, 92 Dateien. Wesentliche Inhalte: `qnxsdp-6.5.0-201007091524-win32.exe` + `qnx_win32_setup.jar` (InstallShield MultiPlatform, Windows-Host), `…-linux.bin` + `qnx_linux_setup.jar` (Linux-Host), `repository/*.tarx` (Self-hosted QNX), `debugging_info/target-armle-v7-debug-201007091524.tgz`, `boot/fs/*.ifs` (QNX-Bootmedium), Dokumentation als PDF. Release Notes (`rel_6.5.0.html`) nennen GCC 4.4 und Binutils 2.20; die ARM-Werkzeuge selbst melden jedoch Binutils 2.19.1. Lizenz: Installer verlangt einen 6.5.0-Lizenzschlüssel, ältere Schlüssel werden laut Release Notes nicht akzeptiert.

Bekannter Medienbefund: 7-Zip meldet einen CRC-Fehler für genau einen Jar-Eintrag (`md5/e14550e8…`, SH4-Datei `qnx6/shle/usr/sbin/named-checkzone`). Für ARMv7 irrelevant; alle 10.217 gestagten Dateien bestehen die MD5-Prüfung.

## Toolchain-Staging (ohne Installer)

`tools/stage_qnx_sdk.py` liest das Jar read-only, rekonstruiert die Pfadzuordnung aus dem InstallShield-Index (zlib-Chunks: MD5 → Länge → Pfad), entpackt standardmäßig nur `x86/{usr,etc,lib}` (Host) und `qnx6/{usr,armle-v7,etc}` (Target) und verifiziert jede Datei gegen ihren MD5-Namen. Zweimaliger Lauf liefert identische Bäume (`diff -rq`).

```powershell
python tools/stage_qnx_sdk.py <scratch>\qnx_win32_setup.jar --dest <scratch>\sdk
```

| Werkzeug (Win32) | SHA-256 |
|---|---|
| `x86/usr/bin/qcc.exe` | `1ad99c14f9fa551609de3ee73b8fcd52b795f0d33229c2fc8ff748a4e1d3790e` |
| `x86/usr/bin/ntoarmv7-gcc.exe` (GCC 4.4.2) | `bcad21bc4302cdc1abbb4d4aeb5d5b2639e302743ada5a10b3a2d8b1906717a2` |
| `x86/usr/bin/ntoarm-as.exe` (Binutils 2.19.1) | `7f0fb20278b96e5b1a57507c049c46f256917e86a20e4e6690e8ef03bd2cf1fd` |
| `x86/usr/bin/ntoarm-ld.exe` | `6de8e3ea4babfa7209495a661f6c61d4d865510608e090ee839252f99da8884d` |

qcc-Profil `gcc_ntoarmv7le` (aus `x86/etc/qcc/gcc/4.4.2/gcc_ntoarmv7le.conf`): `-march=armv7-a -mfpu=vfpv3-d16 -mfloat-abi=softfp`, Assembler `-meabi=5 -EL`, Linker `-m armnto --dynamic-linker /usr/lib/ldqnx.so.2`, Prefix `arm-unknown-nto-qnx6.5.0eabi/4.4.2`. Varianten vorhanden: `gcc_ntoarmv7le{,_cpp,_cpp-ne,_acpp,_acpp-ne,_ecpp,_ecpp-ne,_gpp}{,++}`. OEM-Binaries linken `libcpp-ne.so.4` bzw. `libcpp.so.4`, also Profil `_cpp-ne` (Dinkum, ohne Exceptions) bzw. `_cpp`.

Wichtig für den GNU-Treiber: `ntoarmv7-gcc` ignoriert `-nostdinc++` und zieht sonst die GNU-libstdc++-Header (`usr/include/c++/4.4.2`) vor die Dinkum-Header. `tools/check_qnx_sdk.py --compiler gcc` setzt daher `-nostdinc` und die qcc-Reihenfolge `cpp/c`, `cpp`, `usr/include`, GCC-`include` explizit. Ohne diese Korrektur scheitert der Link mit fehlenden `std::_Rb_tree_*`-Symbolen.

## Standard-Build `tools/qnx_cc.py`

Einzige Quelle der Build-Flags für dieses Projekt; `check_qnx_sdk.py` nutzt sie ebenfalls.

| `--lang` | entspricht qcc-Profil | Laufzeit (NEEDED) | OEM-Vorbild |
|---|---|---|---|
| `c` (Standard) | `gcc_ntoarmv7le` | libc.so.3 | libscreen.so.1 |
| `cpp-ne` | `gcc_ntoarmv7le_cpp-ne` | libcpp-ne.so.4, libm.so.2, libc.so.3 | AndroidAuto, CarPlay, libScreenStream |
| `cpp` | `gcc_ntoarmv7le_cpp` | libcpp.so.4, libm.so.2, libc.so.3 | libautoreceiver.so.1 |

```powershell
python tools/qnx_cc.py --lang cpp-ne -O2 -Wall foo.cpp -o foo
python tools/qnx_cc.py --print-flags --lang cpp-ne -c foo.cpp   # zeigt die vollständige Kommandozeile
```

Gemeinsame Flags: `-march=armv7-a -mfpu=vfpv3-d16 -mfloat-abi=softfp -mlittle-endian -Wa,-mfpu=vfpv3-d16`. C++ zusätzlich `-nostdinc -nostdinc++` mit qcc-Include-Reihenfolge, für `cpp-ne` `-fno-exceptions -D_NO_EX`. Beim Linken `-lcpp-ne` bzw. `-lcpp`, `-lcxa`, `-lm`; nie GNU-libstdc++. C++-Quellen brauchen die Endung `.cpp`, `.cc` oder `.cxx`. Alle drei Varianten wurden gebaut und zeigen die NEEDED-Liste der jeweiligen OEM-Vorbilder.

## Gate-Lauf `tools/check_qnx_sdk.py`

```powershell
$env:QNX_HOST="<scratch>\sdk\x86"; $env:QNX_TARGET="<scratch>\sdk\qnx6"; $env:PATH="$env:QNX_HOST\usr\bin;$env:PATH"
python tools/check_qnx_sdk.py --readelf C:\Strawberry\c\bin\readelf.exe
```

| Modus | Ergebnis |
|---|---|
| `--compiler gcc` (Standard) | PASS für `clock_probe`, `test_ap_trace` (NEEDED libc.so.3) und `qnx_cpp_probe` (NEEDED libcpp-ne.so.4, libm.so.2, libc.so.3); ELF32 LE ARM, EABI5, `/usr/lib/ldqnx.so.2`, keine VFP-Registerargumente, keine Linux-Abhängigkeiten |
| `--compiler qcc` (optional) | `license check failed` – nur mit installiertem Lizenzschlüssel nutzbar |

Compilerwarnungen in `profiler/ap_trace.h` (Vergleiche `ts.tv_sec < 0` u. a. auf unsigned/zu kleinem Typ) zeigen, dass `time_t` in QNX 6.5.0 ARM unsigned 32 Bit ist. Die Prüfungen sind dort wirkungslos, aber harmlos; ein Überlaufschutz für 32-Bit `time_t` ist für den Profiler zu bewerten, bevor er auf dem Ziel läuft.

## ELF/ABI-Vergleich mit OEM

Quelle: `EXTBIN_APPS.bin` SHA-256 `4241058e0d69dfdfaf1b0d7569b5cd42cf8db9c57037d3d6da6e3fbf91d6346c` (Hash erneut bestätigt). Nur benannte Mitglieder temporär extrahiert. Werkzeug: `tools/compare_qnx_abi.py` (GNU readelf 2.42, nur Lesen).

| OEM-ELF | SHA-256 (Präfix) | Compiler | FP_arch | NEEDED aus SDK | Importe gesamt / von SDK gelöst |
|---|---|---|---|---|---|
| bin/AndroidAuto | 797264de… | GCC 4.4.2 | VFPv3-D16 | libm.so.2, libcpp-ne.so.4, libc.so.3 | 229 / 97 |
| bin/CarPlay | 7a80632c… | GCC 4.4.2 | VFPv3-D16 | libpps.so.1, libcpp-ne.so.4, libc.so.3, libm.so.2 | 184 / 101 |
| lib/libautoreceiver.so.1 | e14aa58d… | GCC 4.4.2 | VFPv1 | libusbdi.so.2, libcpp.so.4, libc.so.3 | 158 / 56 |
| lib/libScreenStream.so | 8ade6d6f… | GCC 4.4.2 | VFPv3 | libcpp-ne.so.4, libc.so.3 | 82 / 52 |
| usr/lib/graphics/libscreen.so.1 | b553a3fa… | GCC 4.4.2 | VFPv2 | libc.so.3 | 34 / 34 |
| lib/libcpp.so.4 | 1cfa5440… | GCC 4.4.2 | VFPv2 | libc.so.3 | 76 / 76 |
| lib/libstdc++.so.6 | ec9b5dc1… | GCC 4.4.2 | VFPv3 | libm.so.2, libc.so.3 | 101 / 101 |

Alle: ELF32 LE, ARM, Flags `0x5000002` (EABI5), kein `Tag_ABI_VFP_args` (softfp), `Tag_ABI_PCS_wchar_t: 4`, `Tag_ABI_enum_size: int`.

* **Byte-identisch mit dem SDK:** OEM `libcpp.so.4` = SDK `armle-v7/lib/libcpp.so.4` (`1cfa5440…`), OEM `libstdc++.so.6` = SDK `armle-v7/lib/libstdc++.so.6.0.13` (`ec9b5dc1…`).
* **Ungelöste Importe** sind ausschließlich OEM-/BSP-Schnittstellen: `SAL_*`, `DTS_*`, `CRC32_*` (libXSAL/libTSD/libDebugTrace/libUtilities), `screen_*` (libscreen), `aoa_*`, OpenSSL (`SSL_*`, `X509_*`, `TLSv1_2_client_method`), AirPlay/CoreFoundation-Shim (`CF*`, `AirPlay*`, `HID*`), `H264*`. Keine std::-, `__cxa`-, `__aeabi`- oder libc-Symbole fehlen.
* **Nicht im SDK 6.5.0 GA:** `libscreen.so.1` und Screen-Header (`usr/include/screen` fehlt; nur `gf`, `KD`, `EGL`, `GLES`, `GLES2`), `libssl.so.2`/`libcrypto.so.2` (SDK liefert OpenSSL `libssl.so.1`/`libcrypto.so.1`; OEM nutzt TLS 1.2 → OpenSSL ≥ 1.0.1). Code, der Screen oder OEM-OpenSSL nutzt, braucht passende Header/Stubs aus dem OEM-BSP bzw. einer späteren SDP-Linie und muss gegen die OEM-`.so` gelinkt werden.
* **FP-Attribut:** Mit GCC 4.4.2/Binutils 2.19.1 aus diesem SDK erhält Code mit FP-Instruktionen `Tag_FP_arch: VFPv3`, ohne FP-Instruktionen `VFPv2`; `VFPv3-D16` wie in AndroidAuto/CarPlay wurde nicht reproduziert, auch nicht mit den qcc-Assembleroptionen. Das ist ein Attribut-Unterschied, kein Aufrufkonventionsunterschied (beide softfp; `-mfpu=vfpv3-d16` verhindert Nutzung von d16–d31). Hinweis, dass die OEM-Executables mit einer neueren Binutils-Version (z. B. SP1/SP2 oder BSP-Toolchain) gelinkt wurden.
* **Nicht verglichen:** OEM `libc.so.3`, `libm.so.2`, `libcpp-ne.so.4` liegen nicht in EXTBIN (IFS/STDF). Exakter Symbolsatz und Version dieser Ziel-Runtime bleiben offen; SDK-Hashes zur späteren Gegenprüfung: libc.so.3 `3ea95217…0e00`, libm.so.2 `efae776a…e87c`, libcpp-ne.so.4 `c2c44111…6eb6`.

## Bewertung und nächste Schritte

Machbarkeit: Das SDK 6.5.0 GA ist für neue, eigenständige C/C++-Module, die nur libc/libm/libcpp(-ne) und OEM-Bibliotheken über deren exportierte C-Schnittstellen nutzen, nach statischer Evidenz ABI-passend. Native Integration ist damit nicht mehr am Toolchain-Schritt blockiert; Buildweg ist `tools/qnx_cc.py`. Offen vor Zielnutzung:

1. Unbelegten Hinweis prüfen, dass gas 2.19 einzelne ARMv7-VFP-Instruktionen falsch kodiert (Quelle: README von luka-dev/qnx65-armv7-toolchain): betroffene Instruktionen identifizieren und Disassembly von FP-Code gegen die Referenzkodierung vergleichen, bevor FP-lastiger Code gebaut wird.
2. OEM `libc.so.3`/`libcpp-ne.so.4` aus dem IFS hashen und mit den SDK-Hashes vergleichen.
3. Für Screen/OpenSSL-Code: Header/Import-Stubs aus OEM-Exporten ableiten (nur Deklarationen, keine OEM-Binaries im Repo) und gegen die OEM-`.so` linken.
4. Rekonstruierte Bibliotheken erst nach buildfähigem Quelltext und Symbol-/Relokationsvergleich bauen (AGENTS-Regel: Dekompilierung ist nicht Kompilierung).
5. Optional: qcc-Vergleichsbuild, falls ein Lizenzschlüssel installiert wird.
6. J9/Classfile-46-Toolchain für die Java-HMI separat prüfen (nicht Teil dieses SDK-Checks).
7. Zielausführung der Probes nur durch den Eigentümer am isolierten Prüfstand nach Backup/Recovery-Prüfung.
