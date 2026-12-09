# AppConnect+ – Changelog

Quelle für die Release-Texte: `app-apk.yml` setzt beim Bau auf main alle Abschnitte seit dem vorigen
`app-v…`-Release in den Release-Text (`.github/scripts/release_notes.py`). Die App zeigt diesen Text als
Changelog an (Update-Dialog und Pakete > App-Update > „Changelog aller Versionen“).
Neue Version = neuer Abschnitt `## <version> (<datum>)` oben, ausführlich, auf Deutsch.

## 1.0.45 (2026-12-09)

**Navi-Vorschlagskarte in Android Auto mit Fahrzeugwerten (LSPosed, ungetestet)**
- Neues LSPosed-Modul in der App (Scope `com.google.android.projection.gearhead`). Android Auto 18.3
  liest seine Navi-Vorschläge als `NavigationSuggestion` aus einem Bundle (Schlüssel `name`,
  `formatted_tta`, …; Klassen und Schlüssel sind nicht verschleiert, Analyse im RE-Repo
  `docs/android-auto/aa-wetterkachel-flags.md`). Der Hook ersetzt beim Einlesen `name` und
  `formatted_tta` durch Zeilen mit Fahrzeugwerten aus der App (NavCardProvider).
- Voraussetzung: Root + LSPosed, Modul in LSPosed für Android Auto aktivieren, Android Auto neu starten.
  Schalter unter Werkzeuge > AA-Flags. Ohne LSPosed hat das Modul keine Wirkung.
- Stubs der Xposed-API liegen als eigenes Gradle-Modul `xposedstubs` (nur compileOnly).

**Sammelbau: alles Entwickelte und Ungetestete im Dev-Kanal**
- Enthält zusätzlich alles aus 1.0.42–1.0.44 (unten): Kanalwahl Stabil/Dev, Changelog-Anzeige,
  AA-Flags per Root, VZE-Modul (WeAct), Sound-Kachel in Android Auto (braucht SD-66+ mit aasound),
  WLAN-Aushandlung über den Tunnel.
- Wo die Sound-Einstellungen sind: in Android Auto, App AppConnect+, Kachel „Sound“
  (nicht in der Handy-Oberfläche). Werte nur mit stehendem Tunnel und HMI-Komponente aasound.

## 1.0.44 (2026-12-09)

**Update-Kanal Stabil/Dev (App und SD-Pakete)**
- Pakete > App-Update und Pakete > Verfügbare Pakete haben je eine Kanalwahl „Stabil | Dev“
  (ersetzt den alten Schalter „Test“). Stabil zeigt nur freigegebene Releases, Dev zeigt alles,
  auch neue Baue vor der Freigabe. Standard: Dev (wie bisher der Schalter „Test“ an).
- Neue Baue erscheinen auf GitHub immer als Vorabversion mit der Zeile `Kanal: dev`. Stabil wird ein
  Stand erst, wenn der Workflow `release-kanal` ihn auf Anweisung freigibt. APK/ZIP bleiben dabei
  bitgleich, es ist nur eine Markierung. Alte SD-Releases mit `Kanal: test` zählen als Dev, alte
  `app-v…`-Releases ohne Kanalzeile als Stabil.
- Wechsel Dev → Stabil, App: Android installiert keine kleinere versionCode über eine größere
  (Downgrade-Sperre des PackageInstallers). Ist die installierte Dev-Version neuer als jede stabile,
  zeigt die App zwei Wege: warten, bis eine Version ≥ der installierten stabil wird (kommt dann als
  normales Update), oder „Jetzt auf stabile … zurück“: Einstellungen (JSON) und stabile APK landen in
  Download/AppConnectPlus, danach öffnet Android die Deinstallation; APK installieren und unter
  Pakete „Einstellungen importieren“ wählen.
- Wechsel Dev → Stabil, SD: steckt ein Dev-Paket auf der Karte, bietet die App beim Verbinden das
  neueste stabile Paket an (Dialog „Zurück auf stabiles SD-Paket“). SD-Pakete dürfen abwärts
  übertragen werden, delphi.sh tauscht sie mit Rückfall wie jedes andere.
- Wechsel Stabil → Dev: sofort, beim nächsten Prüfen kommt der neueste Dev-Stand.
- Neu: „Einstellungen exportieren / importieren“ (JSON über den Android-Dateiauswahldialog).
  Achtung: die Datei enthält alle Einstellungen, auch einen eingetragenen HERE-Schlüssel.

**Ausführlicher Changelog in der App**
- Der Update-Dialog zeigt den Sammel-Changelog aller Versionen zwischen installiert und angeboten
  (App) bzw. zwischen Karte und angebotenem Paket (SD), scrollbar, neueste zuerst.
- Pakete: jede Paketkarte klappt per Tippen den vollständigen Changelog auf; App-Update hat
  „Changelog aller Versionen“ (Liste der App-Releases im gewählten Kanal mit Text und Kanal).
- Quelle ist immer der Text des GitHub-Releases. App: dieser Datei, SD: neue Einträge in
  sd-karte/CHANGELOG.txt seit dem vorigen sd-Release.

**Außerdem seit 1.0.43 auf main**
- Werkzeuge > AA-Flags (Root): phenotype.db der Android-Auto-App sichern, bearbeiten,
  zurücksetzen; Suche nur lesend; Liste mit Earth-Flags aus AA 18.3.165004 vorbelegt.
- Werkzeuge > VZE-Modul (WeAct CAN485): Status, Log, OTA aus fw-vze-weact-Releases, Rollback,
  Testmodus (vorbereitet, Modul noch nicht im Auto). WifiNetworkSpecifier hinter API-29-Prüfung.

## 1.0.43 (2026-12-08)

- Neue Kachel „Sound“ in Android Auto (passend zur HMI-Komponente aasound ab SD-66): Lautstärke,
  Dynaudio Klangcharakter (+ Individuell), Dynaudio Klangfokus (+ Balance/Fader), Touchscreen-Ton,
  keine Navi-Ansagen bei Telefonaten. Die Werte kommen aus dem VW-Soundmenü (ASL-Datapool), Befehle
  lösen dieselben HMI-Events aus wie das Soundmenü des Radios.
- War nur Prüfbau (app-dev), kein eigenes app-v-Release.

## 1.0.42 (2026-12-07)

- WLAN-Aushandlung über den Tunnel: Die App startet beim Verbinden mit dem Auto einen
  Local-Only-Hotspot (zufällige SSID und Passwort, kein Root) und schickt die Zugangsdaten durch den
  Tunnel; die HMI-Komponente aawlan verbindet das Radio damit (Schalter WLAN_AUTO).
- War nur Prüfbau (app-dev), kein eigenes app-v-Release.

## 1.0.41 (2026-12-07)

- Tempolimit-Wachhund in VZE automatisch: nach einem Kurzstopp lief das Limit nicht mehr ohne
  „Jetzt starten“.
