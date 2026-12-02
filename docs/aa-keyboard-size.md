# AA-Bildschirmtastatur größer ohne DPI? (2026-11-30)

Frage des Eigentümers: Die AA-Tastatur ist auf dem 800x480-Panel (dpi=110) klein. Lässt sie sich vergrößern, ohne die ganze Oberfläche zu skalieren?

## Befund
Die Tastatur rendert das Telefon in dp. Das Radio liefert nur Angaben zum Bildschirm; es gibt im AA-Protokoll kein Feld für Tastaturgröße und keine Nachricht "Tastatur sichtbar".

Was libautoreceiver (OEM, auch mit Protokoll-Patch 1.7) dem Telefon überhaupt melden kann:

| Nachricht | Felder | Wirkung auf die Tastatur |
|---|---|---|
| VideoConfiguration | codecResolution, frameRate, widthMargin, heightMargin, density, decoderAdditionalDepth, viewingDistance (vom OEM nie gesetzt), pixelAspectRatioE4 | density skaliert alles. Margins verkleinern die Renderfläche (Hochskalieren im Radio wäre wieder globaler Zoom). pixelAspectRatio verzerrt alles. viewingDistance: keine bekannte Nutzung durch das Telefon, würde höchstens global wirken. |
| InputSourceService | keycodes_supported, touchscreen (width, height, type), touchpad, feedback_events_supported | Nur Eingabe, keine Layoutwirkung. |
| ServiceDiscoveryResponse | Kennung, driver_position, session_configuration | Keine. |

Neuere Felder (real_density, ui_config mit Insets/Theme) kennt die OEM-Protobuf-Bibliothek nicht; sie betreffen ebenfalls nur Fläche/Thema, nicht die Tastatur.

Eine Lupe im Radio (Bildausschnitt vergrößern, Touch umrechnen, nur solange die Tastatur sichtbar ist) scheitert daran, dass das Radio nicht erfährt, wann die Tastatur offen ist. Bilderkennung im Zero-Copy-Pfad ist nicht vertretbar.

## Ergebnis
Kein Radio-seitiger Weg, nur die Tastatur zu vergrößern. Optionen: Spracheingabe, Kompromiss-DPI, telefonseitige Tastatureinstellungen (unbelegt).
