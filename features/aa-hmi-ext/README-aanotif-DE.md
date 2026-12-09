# aanotif – Benachrichtigungen und Playlist in der MFA

Stand 09.12.2026, Wunschliste Punkt 1 (Benachrichtigungen) und 2 (Playlist per Lenkrad).

## Weg

Android Auto bietet dafür eigene Protokolldienste (`generic_notification_service`,
`media_browser_service`). Die Bibliothek im Radio hätte die Endpunkte, aktuelle Handys
bedienen diese Dienste aber nicht mehr (Android Auto zeigt Benachrichtigungen selbst als
Kachel im Bild und die Warteschlange in der eigenen Medienansicht). Deshalb kommen die
Daten von der App AppConnect+:

1. App: `NotificationListenerService` (Benachrichtigungszugriff, einmal in den
   Android-Einstellungen erlauben). Neue Benachrichtigungen (keine laufenden, keine
   Gruppen-Zusammenfassungen, nicht von Android Auto/System) und die Warteschlange
   (`MediaController.getQueue()`) der spielenden Medien-App gehen über die bestehende
   Verbindung (Tunnel oder WLAN direkt) als Dateien ins RAM des Radios.
2. Radio: HMI-Komponente `aanotif` liest die Dateien alle 0,5 s.
3. Anzeige: Popup auf der Audio-Seite der MFA (über `aamedia.ClusterHook`) und zwei
   Listen im Telefonmenü des Kombis (über die vorhandene Werteliste von `aacar`).

Keine Änderung am AndroidAuto-Programm, keine neue RC-Variante, keine AP-geschützte Datei.

## Dateien im RAM (`/ramdisk/sdmods/aaapp/`)

| Datei | Schreiber | Inhalt |
|---|---|---|
| `notif.txt` | App | `n <seq>`, dann bis 10 Zeilen `<App>\t<Titel>\t<Text>`, neueste zuerst |
| `queue.txt` | App | `q <seq> <aktive Queue-ID>\t<App>`, dann bis 20 Zeilen `<ID>\t<Titel>\t<Interpret>` |
| `play.txt` | Radio | `<ms> <Queue-ID>` nach Auswahl im Kombi; die App springt hin und löscht die Datei |

## Anzeige

- **Popup:** Zeile 1 Absender (mit `app=1` „App: Absender“), danach der Text, `popup_s`
  Sekunden lang statt Sender/Titel, bei jeder Audioquelle. Danach kommt der normale Text
  zurück (die OEM-Funktion rechnet neu).
- **Telefonmenü:** in `aacar.cfg` list1 die Einträge `@msg Nachrichten` und `@queue Playlist`.
  Die Listen zeigen den Inhalt direkt (keine Platzhalter). Der spielende Titel hat `> ` davor.
  OK auf einem Titel springt in der App zu diesem Titel. Das Kombi meldet danach „Anruf
  fehlgeschlagen“, angerufen wird nie (Kennungen ohne Ziffern, wie bei der Werteliste).

## Schalter und Einstellungen

- `mods/config/aanotif.cfg` (siehe Kommentare in der Datei).
- Komplett aus: `mods/config/schalter/HMI_OFF_aanotif.Component` (GEM-Seite „AA Nachrichten“).
- Log: `mods/log/hmi-ext.log`, Zeilen `notif #<seq> app=.. len=..` und `queue #.. n=.. active=..`.
  Texte nur mit `log=2`.

## Offen / ungetestet

- Sichtbare Zeichen pro Zeile der analogen MFA unbekannt (`width=0` = kein Umbruch).
- Ob Spotify/YouTube Music die Warteschlange über `MediaSession` liefern, zeigt das Log
  (`queue ... n=0` = App liefert keine).
