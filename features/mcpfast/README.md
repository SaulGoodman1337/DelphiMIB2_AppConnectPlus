# mcpfast: schnellere Decoder-Firmware (MCP, IPU2)

Befund und Herleitung: RE-Repo `docs/android-auto/decoder-latenz-iva-hd.md`.

Die OEM-Firmware `mcp.bin` (Cortex-M4 IPU2, steuert den IVA-HD-Decoder) kopiert jedes decodierte Bild in
zwei EDMA-Transfers (Luma, Chroma) in den Ausgabepuffer des AP und wartet danach jeweils fest
`Task_sleep(2)`. Die DMA meldet ihr Ende aber im IPR-Register (OPT TCINTEN=1). `patch_mcp.py` ersetzt die
unbenutzte OEM-Warteschleife 0x85e1d03c durch eine IPR-Abfrage (mit Rückfall auf `Task_sleep(2)` nach
0x40000 Abfragen) und ruft sie an den vier Decoder-Stellen auf (H.264 0x85e10280/0x85e102a4, MPEG-4
0x85e18128/0x85e18144). Danach wird die CRC32 von Record 2 neu gesetzt.

- Eingabe: `build-deps/oem/mcp.bin` (OEM, SHA256 `488588f4…43ab5`, Firmware P0879D)
- Ausgabe im Build (`build-sd.yml`): `mods/bin/mcp/mcp.bin`, SHA256 `f40e93ad…71d5` (v2, 09.12.; v1 in SD-67 war `33294fa6…f9a`)
- Laden: `mods/bin/mcp/mcp.sh --boot` aus `boot.sh`, per `/extbin/apps/bin/ConnectMCP -b … -CRC` mit den
  OEM-Startparametern, nur ohne AA-Sitzung (USB-AOA). Nichts im Flash.
- Schalter: `MCP_FAST` (Patch laden), `MCP_LOG` (MCPUtility -log -get nach `mods/log/mcplog.log`),
  im GEM unter „AA Decoder (MCP)“.
- AP-Protection: keiner der 11 geprüften Pfade wird berührt; `/extbin` bleibt unverändert.

Messung: `profile.log` (aa.cfg `profile=1`), Spalte dec, mit MCP_FAST an und aus vergleichen.
Geschätzt 6,7 → 3–4 ms je Bild, wenn der SYS/BIOS-Tick 1 ms ist (nicht bewiesen).
