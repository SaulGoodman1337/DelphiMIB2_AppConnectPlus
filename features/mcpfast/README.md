# mcpfast: schnellere Decoder-Firmware (MCP, IPU2)

Befund und Herleitung: RE-Repo `docs/android-auto/decoder-latenz-iva-hd.md`.

Die OEM-Firmware `mcp.bin` (Cortex-M4 IPU2, steuert den IVA-HD-Decoder) kopiert jedes decodierte Bild in
zwei EDMA-Transfers (Luma, Chroma) in den Ausgabepuffer des AP und wartet danach jeweils fest
`Task_sleep(2)`. Die DMA meldet ihr Ende aber im IPR-Register (OPT TCINTEN=1). `patch_mcp.py` ersetzt die
unbenutzte OEM-Warteschleife 0x85e1d03c durch eine IPR-Abfrage und ruft sie an den vier Decoder-Stellen auf (H.264 0x85e10280/0x85e102a4, MPEG-4
0x85e18128/0x85e18144). Danach wird die CRC32 von Record 2 neu gesetzt.

- Eingabe: `build-deps/oem/mcp.bin` (OEM, SHA256 `488588f4…43ab5`, Firmware P0879D)
- Ausgabe im Build (`build-sd.yml`): `mods/bin/mcp/mcp.bin`, SHA256 `589d72a2…68ea` (v3, 09.12. abends;
  v2 `f40e93ad…71d5` nie gebaut; v1 in SD-67 bis SD-73 `33294fa6…f9a`)
- Abfrage-Quelle: `poll_v3.s` + `poll_v3.ld` (`llvm-mc -triple=thumbv7em-none-eabi`, `ld.lld -T poll_v3.ld`,
  46 Byte; die Bytes stehen als `POLL_NEW` in `patch_mcp.py`)
- Laden: `mods/bin/mcp/mcp.sh --boot` aus `boot.sh`, per `/extbin/apps/bin/ConnectMCP -b … -CRC` mit den
  OEM-Startparametern, nur ohne AA-Sitzung (USB-AOA). Nichts im Flash.
- Schalter: `MCP_FAST` (Patch laden), `MCP_LOG` (MCPUtility -log -get nach `mods/log/mcplog.log`),
  im GEM unter „AA Decoder (MCP)“.
- AP-Protection: keiner der 11 geprüften Pfade wird berührt; `/extbin` bleibt unverändert.

Messung: `profile.log` (aa.cfg `profile=1`), Spalte dec, mit MCP_FAST an und aus vergleichen.
Geschätzt 6,7 → 3–4 ms je Bild, wenn der SYS/BIOS-Tick 1 ms ist (nicht bewiesen).

## Versionen der Abfrage

| Version | Ablauf | Ergebnis |
|---|---|---|
| v1 (SD-67…73) | IPR bis 0x40000 Mal am Stück abfragen, dann `Task_sleep(2)` | 3,5 ms je Bild, aber erstes Bild jeder Sitzung genau 75 ms (146 ms) = Timeout |
| v2 (nie gebaut) | Runden zu 0x2000 Abfragen + `Task_sleep(1)`, max. 8 | hätte den Schaden auf ≤ 26 ms begrenzt, Ursache nicht behoben |
| v3 (main, nicht gebaut) | zuerst `IECR(ev)` (Kanal-Interrupt aus), dann wie v2 | behebt die Ursache: die OEM-ISR 0x85e2c7a0 kann das Fertig-Bit nicht mehr wegquittieren |

Ursache (RE-Repo `docs/android-auto/decoder-latenz-iva-hd.md` §12): Die Kanal-Einrichtung 0x85e1cf94 schaltet per
IESR den Abschluss-Interrupt der Kanäle 0x10/0x11 ein. Die EDMA-ISR 0x85e2c7a0 liest IPR, ruft die Stub-Callbacks
(„Decoder dmaLumaCompleteIsr not implemented“) und löscht das Bit per ICR. Mit der OEM-Firmware war das egal (fester
Sleep), mit mcpfast verpasst die Abfrage dann das Fertig-Bit und läuft in den Timeout.
