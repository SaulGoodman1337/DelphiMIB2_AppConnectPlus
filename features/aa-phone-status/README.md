# AA PhoneStatus host prototype (#10)

Host-Test: `c++ -std=c++98 -Wall -Wextra -Werror -pedantic phone_status.cpp test_phone_status.cpp -o phone_test && ./phone_test` (zusätzlich mit `-fsanitize=address,undefined` grün, GCC 13.3 Host). Keine QNX-Target-Build, kein OEM-ABI, keine Registrierung, keine DSI-Brücke, kein HMI, keine Ausführung auf dem Gerät. Single-threaded; Aufrufer serialisiert Lifecycle und Events.

## Umfang
- `decode()`: isolierter Decoder für eine bereits demultiplexte 0x8001-Nutzlast. Schema gemäß [native wire](../../docs/analysis/aa-phone-status-native.md) und Feldnamen/Enum-Werte gemäß [ELF-Symbolen](../../docs/analysis/aa-phone-status-elf-symbols.md): PhoneStatus{1 calls repeated, 2 signal_strength uint32 optional}, Call{1 phone_state enum required, 2 call_duration_seconds uint32 required, 3 caller_number, 4 caller_id, 5 caller_number_type, 6 caller_thumbnail}.
- `Model`: Session-Gate nach Muster von aa-cluster-navigation/aa-metadata. Epoch und Quellenfreigabe (`owner`) kommen vom autorisierten OEM-Pfad, nie aus Wire-Daten. `oemPriority` modelliert OEM-Telefonie-Vorrang (z. B. aktiver HFP-Anruf): AA-Cache wird verworfen, Eingaben ignoriert, nach Ende nichts wiederhergestellt.
- 0x8002 (PhoneStatusInput, TX) wird nie erzeugt oder verarbeitet. Keine Anrufaktionen.

## Prototyp-Entscheidungen (nicht belegtes OEM-Verhalten)
- Jede akzeptierte Nachricht ersetzt den Gesamtzustand: fehlende Calls = keine Calls, fehlendes Signal = unbekannt (nicht 0). Snapshot-Semantik braucht Trace-Validierung.
- Unbekanntes `phone_state` (außerhalb 1..6) verwirft die gesamte Nachricht und leert den Cache. Begründung: Validator 0xa65ac begrenzt auf 1..6, ein ungültiger Wert lässt das Pflichtfeld in protobuf-lite ungesetzt, IsInitialized (Maske 3) schlägt fehl. Aus Pseudocode abgeleitet, nicht per Assembly/Trace bestätigt.
- Doppelte Skalarfelder werden abgelehnt (strenger als protobuf "last wins"). Unbekannte Felder werden übersprungen.
- Limits: 256 KiB Paket, 8 Calls, 256 Byte je String (UTF-8, keine Steuerzeichen). Prototyp-Werte, keine OEM-Limits.
- Signalstärke nur als Rohwert; Skala unbelegt, keine Umrechnung auf DSI `TelephonyState.signalStrength`.
- Receiver-Enum (IN_CALL..MUTED) ist nicht das DSI-`CallState.status`-Enum. Keine DSI-Abbildung, keine erfundene direction/uniqueCallID.
- Thumbnail: nur Präsenz und Größe, Bytes werden weder kopiert noch dekodiert.
- Nummer/Name/Typ werden nur im Speicher gehalten, nie protokolliert, und bei Session-Ende, Quellenverlust, OEM-Vorrang oder ungültiger Nachricht gelöscht.

## Offen
Registrierung und Producer-Kette Receiver→DSI, Callback-Layout (0x78-Record vs DSI 0x84), Enum-Abbildung, Signalskala, Thumbnail-Ressourcen, OEM-Adapter. Native Integration blockiert durch QNX-Toolchain (#8). Testdaten sind synthetisch, keine echten Telefon-Traces.
