# Android Auto PhoneStatus – Issue #10

Stand 30.11.2026. Dokumentationsbasierte Voranalyse; keine neue Dekompilierung. Quellen: [Capability-Katalog](../CAPABILITIES.md), [HMI-Analyse](hmi-autostart.md), [Originalexporte](ARCHIVE.md).

## Befund und Grenzen
- PhoneStatusEndpoint in libautoreceiver laut Capability-Katalog vorhanden. Konstruktor, Registrierung, Wire-IDs, Felder und Callback-ABI noch nicht nachgewiesen.
- AndroidAutoTarget, MIBHMI/batch-0090.txt: CallState und TelephonyState laut HMI-Analyse Abschnitt D reine Trace-Callbacks. Keine Weiterleitung der Nutzdaten nachgewiesen. Das ist kein Beweis, dass beide vom PhoneStatusEndpoint gespeist werden.
- Bluetooth-Telefonie vorhanden; deren Quellen- und Anrufpriorität muss unverändert bleiben. Keine Annahme, dass AA Signalstärke, Akku oder Netzbetreiber liefert.

## Reproduzierbarer nächster Analysepass
1. Native Exporte aus ARCHIVE.md anhand der dortigen Hashes prüfen. In Symbolen und Pseudocode nach PhoneStatusEndpoint, PhoneStatus, TelephonyState, CallState suchen. Pro Treffer Binary, Hash, VA, Funktionsname, Xrefs und Exportdatei erfassen. routeMessage, Parser, IsInitialized, Serializer, Discovery und Callback-Vtable getrennt untersuchen; keine IDs aus anderen Channels übernehmen.
2. AndroidAuto und AndroidAutoServices auf direkte und indirekte Registrierung sowie Callback-Implementierungen untersuchen. DSIAndroidAuto2 Interface, Listener, Proxy und Dispatcher mit javap -p -c -s -constants abgleichen; Argumentreihenfolge und validFlag aus Aufrufern belegen, nicht aus Namen raten.
3. Native Telefon-HMI und Bluetooth-Adapter auf tatsächliche Status-Consumer und Geräte-Ownership prüfen. CallState nicht mit TelephonyState gleichsetzen. Keine Änderungen an HFP, Anrufsteuerung oder OEM-Prioritäten.

## Integrationsvertrag (Entwurf, kein OEM-ABI)
Statuswerte einzeln optional; unbekannt ist nicht null Prozent oder kein Empfang. Nur bestätigte aktive autorisierte AA-Session und bestätigte OEM-Quellenzuordnung akzeptieren. Bei Disconnect, Quellenverlust oder Sessionwechsel alle AA-Werte invalidieren; verspätete Events alter Sessions verwerfen. Keine Telefonnummern, Kontakte oder Betreiberkennungen protokollieren. Kein Ersatz bestehender Bluetooth-Werte ohne belegte Quellenfreigabe. Keine Capability ankündigen, bevor der vollständige Pfad implementiert ist.

## Abnahmematrix
| Fall | Erwartung |
|---|---|
| Keine AA-Session | OEM-Telefonanzeige unverändert |
| Gültiges Event, bestätigte Quelle | Nur tatsächlich belegte Felder aktualisieren |
| Unbekanntes Enum / fehlendes Feld | Betroffenen Wert als unbekannt behandeln |
| Quellenwechsel / Disconnect | AA-Cache löschen, OEM-Pfad unverändert |
| Verspätetes Event alter Session | Verwerfen |
| Aktiver HFP-Anruf | OEM-Anrufanzeige und Prioritäten unverändert |
| Aktuelles Telefon ohne Service | Keine fiktiven Werte, keine erzwungene Registrierung |

Status: Analyse begonnen. Keine neuen Wire-Felder oder ABI nachgewiesen, keine Tests ausgeführt, kein Target-Patch. QNX/J9-Build abhängig von #8; tatsächliche Telefonverhandlung und Geräteprüfung offen.
