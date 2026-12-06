# Weitere Radio-Bausteine

| Ordner | Funktion |
|---|---|
| `features/aa-link` | App ↔ Radio durch den AA-Datenstrom: WASM-Hook `mib2link` für aa-proxy-rs und Radio-Seite (`link=1`); Dateiprotokoll INFO/READ/OPENW/WRITE/CLOSE/REMOVE/LIST/MKDIR |
| `features/aa-flash` | `delphi.sh` v2: Flash aus der App, automatischer Rückfall |
| `features/bt-audio` | Bluetooth-Telefonie Breitband (WBS/mSBC): Monitor, Trace |
| `features/bt-persist` | Bluetooth-Kopplung und WLAN-Netze nach Start ohne Karte sichern |
| `features/cpupin` | Kern-Aufteilung für fremde Prozesse (Run-Masken über `/proc/<pid>/as`) |
| `features/dcan2` | DCAN-Register lesen (`dcan2read`, nur lesend) |
| `features/chipid` | Chip-ID lesen (nur lesend) |
| `features/full-backup` | `mibdump` + `backup.sh`: FS0 und eMMC auf die Karte (nur lesend, mit Prüfung) |
| `features/ssh-dropbear` | SSH über WLAN und USB-Ethernet, flüchtig, ohne Änderung an Flash oder `/etc` |
| `features/wlan-no-ignition` | WLAN ohne Zündung (`wlanhold`, `wlanign`) |
| `app/radio/aaappd` | Dienst für die WLAN-Direktverbindung (TCP 7315, HTTP 7313) |

---
