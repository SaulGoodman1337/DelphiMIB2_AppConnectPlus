# Private (selbst installierte) Apps in Android Auto: was nötig ist

Stand 30.11.2026. Reine Recherche, keine Binary-Änderung. Basis: RC8-Config (`mods/aa/aa.cfg`), SD-Image aus PR #46.

## Befund
Die bisherige Kennung `model=Desktop Headunit` / `hu_model=Desktop Headunit` ist **falsch geschrieben**. Android Auto erkennt die Entwickler-Head-Unit nur an `Google` / `Desktop Head Unit` (mit Leerzeichen). Mit der falschen Schreibweise wird das Radio wie eine normale Head Unit behandelt, und selbst installierte Apps werden gefiltert.

## Wie Android Auto Apps prüft (Gearhead `CAR.VALIDATOR`)
Quelle: Decompilat-Analyse von AA 17.7 in [Fermata #846](https://github.com/AndreyPavlenko/Fermata/issues/846) (Drittquelle, nicht selbst geprüft). Reihenfolge, die erste zutreffende Regel entscheidet:

1. Paket vorhanden und aktiv.
2. Installer ermitteln (Android 11+: `getInitiatingPackageName`).
3. Server-Sperrliste.
4. `res/xml/automotive_app_desc.xml` muss den App-Typ deklarieren.
5. **Entwickler-Head-Unit:** meldet die Head Unit `Google` / `Desktop Head Unit` (auch `Google`/`tangorpro [AAR]`, `Panasonic`/`Seahawk [AAR]`) **und** ist ein serverseitiges Google-Flag aktiv, entfallen alle weiteren Installer- und Allowlist-Prüfungen.
6. Head-Unit-Einschränkungen aus App-Metadaten.
7. Erlaubt bei Play-Installer, Play-Bibliothek, Google-App, Server-Override usw.
8. Server-Allowlist (nur Google-Zertifikate).
9. Entwickleroption „Unbekannte Quellen“, aber nur für MEDIA, Legacy-NAVIGATION, NOTIFICATION, SMS, SERVICE, OEM, NATIVE_APP. **Nicht** für PROJECTION (Fermata Auto, Screen-Mirror, Video-Apps), TEMPLATE (Car App Library) und MESSAGING.
10. Sonst `Package DENIED; failed all other checks`.

## Was die Google DHU meldet (belegt im Code)
[aa-proxy-rs](https://github.com/manio/aa-proxy-rs) `src/mitm.rs`, Option `developer_mode` („Emulates a Google Head Unit, allowing installation and use of apps that are normally unavailable“) setzt in der ServiceDiscoveryResponse genau:

| Feld | Wert |
|---|---|
| `make` | `Google` |
| `model` | `Desktop Head Unit` |
| `head_unit_make` | `Google` |
| `head_unit_model` | `Desktop Head Unit` |

`year`, `vehicle_id`, `head_unit_software_build`, `head_unit_software_version` werden nicht geändert. Zusätzlich setzt aa-proxy dieselben Werte im neueren Untermessage `headunit_info`. Das gibt es im GAL-1.3-Receiver des Radios nicht; ob Android Auto bei fehlendem `headunit_info` auf die Top-Level-Felder zurückfällt, ist **nicht belegt** (vermutlich ja, da ältere Head Units es nie senden).

## Zertifikate
Die Prüfung in Schritt 5 liest nur Make/Model. Ein Bezug zum Client-Zertifikat (`setClientCreds`) ist in keiner Quelle beschrieben. Vermutung: OEM-Zertifikat bleibt unkritisch, solange die Authentifizierung durchläuft.

## Grenzen
- Schritt 5 hängt an einem **Google-Serverflag**. Google kann den Weg jederzeit ohne App-Update abschalten.
- Fermata und Vela vermuten, dass zusätzlich der AA-Entwicklermodus am Telefon aktiv sein muss (nicht belegt, kostet nichts).
- Was eine App mit 1.3 darstellen kann, bleibt durch den Receiver begrenzt (Video 800x480, keine neuen Dienste). Media- und Launcher-Apps funktionieren grundsätzlich.
- Installer-Spoofing per `adb install -i com.android.vending` reicht laut Fermata und Vela nicht (Shell bleibt initiierender Installer). Funktionierende Wege ohne DHU: KingInstaller (klassisch oder Shizuku), Root + Xposed.

## Testschritte
1. `mods/aa/aa.cfg` mit `model=Desktop Head Unit` und `hu_model=Desktop Head Unit` (exakt so, `make`/`hu_make` = `Google`) auf die SD, Radio neu starten.
2. Telefon: Android-Auto-Einstellungen → Version 10× antippen → Entwicklereinstellungen erlauben. Dort „Unbekannte Quellen“ aktivieren (Application Mode auf „Developer“, falls vorhanden).
3. Telefon: Android Auto → Einstellungen → Verbundene Autos: altes Auto „Volkswagen“/„Google“ entfernen, damit keine zwischengespeicherte Kennung bleibt. Optional AA-Cache leeren.
4. Verbinden, dann in AA → „Launcher anpassen“ prüfen, ob die App auftaucht.
5. Wenn nicht: `adb logcat -s CAR.VALIDATOR` beim Verbinden mitschneiden. „Package DENIED“ mit Paketnamen zeigt, welche Regel greift.

Quellen: [Google: Test in real vehicles / Unknown sources](https://developer.android.com/training/cars/testing), [aa-proxy-rs](https://github.com/manio/aa-proxy-rs), [Fermata #846](https://github.com/AndreyPavlenko/Fermata/issues/846), [Vela #86](https://github.com/PimpinPumpkin/Vela/issues/86), [UnknownAuto](https://github.com/GitMag/UnknownAuto), [Installer-Spoofing](https://xitee1.github.io/android/sideload-an-android-app-and-spoofing-the-installer).
