# RC29-BT – Bluetooth- und Kanal-Logger für AA

Status: Prüfstand (Emulator: emu_bt 29, emu_gps 23, emu_rc27 10, emu_rc26 12, emu_rc25 12, emu_rc24 16, emu_rc23 6,
emu_rc22 21, emu_rc21 17, emu_rc20 44, emu_rc19 PASS; OEM-Lib und lib v62), **nicht am Radio getestet**.

RC29 = RC28-GPS v2 plus Bluetooth-/Kanal-Logger (`bt=1`, im Paket an). Alles andere wie RC28.

## Was es zeigt
`<Karte>/mods/log/bt.log`, eine Zeile pro Ereignis:
| Zeile | Bedeutung |
|---|---|
| `D label=.. device=.. icons=..` | Dienstabfrage des Handys: Name, den das Handy/aa-proxy dem Radio meldet |
| `A car=..` | BT-Adresse des Radios, die AA dem Handy meldet |
| `M method=..` | Pairing-Methode, die AA anbietet |
| `P phone=.. method=..` | Das Handy bittet das Radio um BT-Kopplung (Adresse des Handys) |
| `R already_paired=0/1` | Antwort der VW-Telefonseite (1 = schon gekoppelt) |
| `K auth len=.. data=..` | Kopplungsdaten (Passkey) ans Handy |
| `L delayed pairing requested` | AA verschiebt die Kopplung |
| `C open svc=.. ch=..` / `C close ..` | jeder Kanal, den das Handy öffnet/schließt (Service-ID) |

So sieht man, welche Adresse das Handy (bzw. aa-proxy) für die Kopplung meldet, was das Radio antwortet und
ob Kanäle geöffnet werden, die wir noch nicht kennen.

## Technik
Nur Laufzeit-Hooks im RAM, einmal pro AA-Prozess beim GalReceiver-Start: 7 GOT-Slots (BluetoothEndpoint,
onChannelOpened/Closed) und 2 RW-vtable-Slots (Pairing-Anfrage 0x175e18, Dienstabfrage 0x175f08). Jeder Wrapper
loggt und ruft das Original unverändert auf. Passt ein Slot nicht, steht `E hook not set` im Log und nichts
wird geändert. `bt=0` = exakt RC28. Keine AP-geprüfte Datei betroffen.

Bauen: Quellen RC27-AFReply + `src/rc28-to-rc29.patch` + `src/gps.c` + `src/bt.c`, dann `sh build_blob.sh` und
`python3 build_rc29.py AndroidAuto.RC19-ZeroCopy <Ordner>`.
