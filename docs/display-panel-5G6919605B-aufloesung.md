# Display 5G6 919 605 B: Panel und Auflösung (Stand 2026-11-30)

Nur Recherche, keine Änderung am Gerät oder an der Firmware.

## Panel

- 5G6919605B ist die 8-Zoll-Glas-Bedieneinheit (NAV+APP) für MIB2/MIB2.5 (Golf 7, Passat B8, Tiguan, Arteon, Polo AW). Händler geben nur "8 inch TFT LCD, Touch" an, kein Panelcode.
- Einziger gefundener Panelcode im Zusammenhang mit VW-8-Zoll-MIB: **AUO C080EAT01.0** (Ersatz-LCD "for VW 275 MIB Radio", opuradio.com). Laut AERI-Datenbank: AUO, 8 Zoll, **1280x720**, LED-Backlight.
- Nicht bestätigt: Keine Quelle verknüpft C080EAT01.0 direkt mit 5G6919605B. Für Gewissheit braucht es ein Foto vom Panel-Etikett (Rückseite des LCD nach dem Öffnen) oder vom Typschild.

Quellen: https://www.aeri.com/pn/auo/c080eat01.0 , https://www.opuradio.com/products/8inch-c080eat010-lcd-display-with-touch-screen-for-vw-275-mib-radio-replacement-2201 , https://eurocarupgrades.com.au/vw-discovery-media-mib-2-5-8-inch-touch-screen-display-upgrade-oem.html

## Was das Radio ausgibt (Firmware, siehe rc1-first-device-test-display-refresh.md)

- graphics.conf (jacinto6 und jacinto6-debug): display 2, J6-LCD1 -> LVDS, video-mode 800 x 480 @ 60.
- libwfdcfg-delphi-j6.so enthält nur zwei Timing-Einträge, beide 800x480 aktiv (33,2 MHz bzw. 30 MHz Pixeltakt, ca. 60 Hz). Kein 1024er- oder 1280er-Modus eingebaut.
- Die Zeilen-Gesamtlänge inkl. Austastung beträgt 1054 bzw. 929 Pixel. Die oft genannte "~1024x480" ist vermutlich diese Gesamtlänge, nicht die sichtbare Auflösung.
- AA-Pfad (ScreenStreamStart) initialisiert 800x480; AA meldet codecResolution 1 = 800x480.

Folge: Das Radio schickt immer 800x480 über LVDS. Hat das Panel mehr Pixel (z. B. 1280x720), skaliert der Controller in der Bedieneinheit hoch. Das erklärt den Eindruck "feiner als 800x480" (kein sichtbares Pixelraster), bringt aber keine zusätzlichen Bildinformationen.

## Höhere AA-Auflösung

- libautoreceiver kennt 1=800x480, 2=1280x720, 3=1920x1080 (v0.2.2-flow-control-quality.md).
- Decoder: Jacinto 6 IVA-HD (TI HDVICP2) ist laut TI für H.264 bis 1080p60 ausgelegt. Die MCP-Erzeugung setzt maxFrameRate 30000, maxBitRate 10 Mbit/s, maxWidth/Height aus dem Kontext. Eine Messung, dass der Decoder bei 800x480 am Limit ist, gibt es im Repo nicht; die Profiler-Daten zeigen den Großteil der Zeit in screen_post_window, Copy 2,1 bis 3,8 ms.
- 1280x720 vom Handy würde trotzdem auf 800x480 Ausgabe herunterskaliert werden (2,4x mehr Daten pro Frame, Touch-Mapping und Margins müssten angepasst werden). Gewinn höchstens etwas glattere Schrift durch Supersampling.
- Echte Mehrauflösung bräuchte einen anderen LVDS-Modus (graphics.conf/libwfdcfg bzw. /etc/user_timing.cfg) plus eine Bedieneinheit, die diesen Modus annimmt, und das ganze VW-HMI ist auf 800x480 gebaut. Ohne Panel- und Controller-Datenblatt nicht realistisch und riskant.

## Kann QNX das Panel nativ ansteuern? (Analyse 2026-11-30, nichts am Gerät ausgeführt)

### Woher das Timing kommt
- screen-cda wird im IFS (STDF) mit `GRAPHICS_ROOT=/extbin/apps/usr/lib/graphics/jacinto6` gestartet, sehr früh beim Boot (vor dem SD-Hook, der erst ca. 25 s nach procman läuft). Es lädt graphics.conf und daraus `libwfdcfg-delphi-j6.so` + `libWFDjacinto6.so`.
- graphics.conf: LCD1 (DPI-Ausgang des J6) -> LVDS/Serializer -> Display, `video-mode = 800 x 480 @ 60`, Framebuffer-Klasse auf diesem Display.
- libwfdcfg-delphi-j6.so (Quelle laut String `AP_ModeLib_Screen/.../wfdcfg-j6.c`) wählt in `wfdcfg_mode_list_create` per Datei-Schalter (access()):
  - `/home/root/user_timing_yes` + gültige `/etc/user_timing.cfg` -> für LCD1 wird genau EIN eigenes Timing geliefert ("LCD1 port -> return user timing").
  - `/home/root/delphi_pag_abt_yes` -> zweites eingebautes 800x480-Timing (30 MHz, für ein anderes ABT, vermutlich Porsche).
  - sonst erstes eingebautes 800x480-Timing (33,2 MHz).
- user_timing.cfg-Format (aus Strings): Zeilen mit `port=LCD1 clock=<kHz> hpixels= hfp= hbp= hsw= vlines= vfp= vbp= vsw= flag=INVERT_...`. isTimingOk prüft Pixeltakt > 0, Pixel/Zeilen > 0, Refresh 30..120 Hz. Bei Parse-Fehler wird die Datei verworfen und das eingebaute Timing benutzt.
- Ein Delphi-Entwicklermechanismus für andere Timings ist also schon eingebaut; dafür muss keine Binärdatei gepatcht werden.

### Link zum Display
- MIB2-Standard -> ABT (Bedieneinheit) über 4-pol. HSD, laut Nickl "FPD-Link II (MIB2_ABT)" (https://www.nickl.de/en/Products/Accessories/ImageHubCables/102/), 7"-ABT dort mit 800x480 angegeben.
- VIP-Firmware: ABT hat eigenen Controller mit eigener Firmware (Bootloader/SWDL, ABTUpdate im IFS), VIP überwacht `LVDS_LOCK`/`LVDS_UNLOCKED 5sec`, Touch/Tasten als HID über den Rückkanal.
- Typische FPD-Link-II-Serializer/Deserializer (z. B. TI DS90UR905/906) schaffen 5 bis 65 MHz Pixeltakt. 1280x720@60 braucht nach CEA 74,25 MHz, mit Reduced Blanking ca. 64 MHz, also an der Grenze; 1280x720@50 oder 1024x600@60 wären im Bereich. Die konkreten Chips auf Radio- und Displayseite sind nicht bestätigt.
- Größte Unbekannte: Wenn das Panel 1280x720 hat, skaliert ein Scaler/TCON im ABT 800x480 hoch. Ob er andere Eingangsauflösungen erkennt oder fest auf 800x480 programmiert ist, ist unbekannt (ABT-Firmware nicht im Repo).

### Möglicher Testweg ohne AP-geschützte Dateien (nur Vorschlag)
1. Nur lesen: per SSH `sloginfo | grep wfdcfg` (dumpTiming des aktuellen Modus), `ls /home/root` (welche Schalter existieren), Foto vom Panel-Etikett, ABT-Firmware aus dem Update-Paket auf Chip-/Auflösungsstrings prüfen.
2. Test nicht persistent: im RAM `/ramdisk/user_timing.cfg` und eine geänderte graphics.conf anlegen und per QNX-Pfadnamen-Link (`ln -sP`, lebt nur im procnto, nichts wird in Flash geschrieben) auf `/etc/user_timing.cfg`, `/home/root/user_timing_yes` und die graphics.conf legen. Keine der 11 AP-Dateien wird berührt.
3. Weil screen-cda vor dem SD-Hook startet, wirkt das nur nach einem Neustart des Grafikstacks im laufenden Betrieb (screen-cda + HMI). Das kann zu Platform-Restart führen. Nach jedem Reboot sind alle Links weg und das Original-Timing ist zurück.
4. Erst konservativ testen (z. B. 800x480 mit leicht anderem Blanking, dann 1024x600@60, dann 1280x720 mit Reduced Blanking).

### Risiken
- Schwarzes/flackerndes Display, wenn Serializer, Deserializer oder ABT-Scaler den Modus nicht annehmen; VIP meldet nach 5 s LVDS_UNLOCKED, möglicherweise ABT-Reset oder Fehlerspeichereintrag. Abhilfe: Reboot (nicht persistent).
- Das gesamte VW-HMI, Splash und Touch-Mapping sind auf 800x480 gebaut. Selbst wenn das Display 720p annimmt, wäre die HMI klein in einer Ecke oder müsste per GPU skaliert werden, und Touch-Koordinaten passen nicht mehr. Ein brauchbares Ergebnis wäre ein großes eigenes Projekt (AA-Vollbild in 720p, HMI hochskaliert).
- Persistente Schalter in /home/root vermeiden; bei Fehlkonfiguration bliebe das Display nach jedem Boot dunkel, Zugriff nur noch per SSH.

## Nachtrag 2026-11-30: Gerätecheck, Etikett, Update-Paket
- Radio (SSH): /home/root enthält weder user_timing_yes noch delphi_pag_abt_yes -> aktiv ist das erste eingebaute Timing (800x480, 33,2 MHz, 1054x525). sloginfo enthält keine wfdcfg-Zeilen mehr (Puffer seit Boot überschrieben).
- Gehäuse-Etikett der Bedieneinheit: "5G6 919 605", Typ "ABT_Std-2", Hersteller Continental/VDO (A2C15166100, A2C99819601), Made in Germany. Kein LCD-Panelcode außen sichtbar.
- Update-Paket auf dem PC (metainfo2.txt, Release MST2_EU_VW_P0879D): keine ABT-/Display-Komponente. Enthalten sind MMC01, AP_ZR_NAV2, 78K0R (HKP = Tasten-/System-MCU im Radio, keine Panel-/Auflösungsstrings), BT, GPS, INIC, AMP usw. Die ABT-Firmware wird per im_abtupdate/VIP-SWDL eingespielt, liegt aber nicht in diesem Paket.
- Nächste mögliche Quellen: Händler-/SWaP-Paket mit ABT-Komponente oder Dump der ABT selbst.

## user_timing.cfg-Format (aus libwfdcfg-delphi-j6.so entschlüsselt) und Testskript
- Struktur wfdcfg_timing: clock(kHz), hpixels, vlines, hsw@12, vsw@14, hfp@16, vfp@18, hbp@20, vbp@22, flags. Eingebaut #1: 33200 800x480 hsw126 hfp40 hbp88 vsw4 vfp10 vbp31 flags 0x3 (INVERT_HSYNC|INVERT_VSYNC); #2 (PAG ABT): 30000 hsw48 hfp41 hbp40 vsw3 vfp26 vbp29.
- Parser: Trenner " ,\n\r", Kommentare "#" und "//", `port=2` = LCD1 (1 = HDMI, 4 = LCD3), Schlüssel clock= hpixels= hfp= hbp= hsw= vlines= vfp= vbp= vsw=, je Flag ein eigenes `flag=NAME`.
- Testskript: tools/restest/restest.sh (Modi 1 = 800x480 Original, 2 = 1024x600@60, 3 = 1280x720@60 RB 64 MHz, 4 = 1280x720@50 RB, 5 = 1280x720@60 CEA 74,25 MHz). Es beendet screen-cda, startet es mit eigenem GRAPHICS_ROOT in /ramdisk neu und macht nach der Haltezeit automatisch alles rückgängig. Am Gerät noch ungetestet.

## Erster Gerätetest 2026-11-30 (Modus 3, 1280x720@60 RB, 64 MHz)
- Radioseite funktioniert: wfdcfg "found file switch", "user timing check ok", dumpTiming 1280x720 total 1440x741, 59,979 Hz, "LCD1 port -> return user timing"; screen-cda startet mit dem Modus, keine wfd-Fehler außer dem erwarteten vsync-ESRCH beim Beenden.
- Lauf 1 (07:00) komplett inkl. automatischem Rückweg; HMI stürzt durch den screen-cda-Neustart ab, Telnet bleibt. Lauf 2 (07:04) endet während der Haltezeit mit Radio-Neustart (vermutlich Plattform-Neustart nach HMI-Absturz).
- Offen: ob die ABT das 720p-Signal darstellt (Beobachtung des Displays). screenshot kennt -file nicht; Testbild jetzt per gles2-gears während der Haltezeit.

## Zweiter Gerätetest 2026-11-30: ABT nimmt 1280x720 an
- Modus 3 (1280x720@60, Reduced Blanking, 64 MHz) mit gles2-gears: Das Display zeigt bildschirmfüllend bewegte Zahnräder (Foto des Nutzers). Strecke Radio -> FPD-Link -> ABT -> Panel akzeptiert also 720p bei 64 MHz.
- Offen: Stellt die ABT 1:1 dar (natives 1280x720-Panel) oder skaliert sie herunter? Nächster Test mit 1px-Testbildern (pattern-WxH.png über eine iv-Kopie), Vergleich Modus 1 (800x480) gegen Modus 3.

## Ergebnis 1px-Testbild 2026-11-30: Panel ist nativ 800x480
- Modus 3 mit pattern-1280x720.png (Kreuz bei 640/360, 1px-Rahmen rot): Am Display liegt das Kreuz bei ca. 80 % Breite / 75 % Höhe, roter Rahmen nur oben und links, rechts unten nur der 2px-Streifenbereich (y < 540), keine Farbbalken. 1px-Streifen und Schachbrett scharf.
- Schluss: Die ABT_Std-2 nimmt 1280x720@60 (64 MHz) an, stellt aber nur das linke obere 800x480-Fenster 1:1 dar (kein Scaler). Das Panel ist nativ 800x480; die AUO-C080EAT01.0-Vermutung (1280x720) ist für dieses Gerät widerlegt.
- Folge: Höhere AA-Auflösung bringt auf diesem Display nichts. 800x480 bleibt Zielauflösung; Zero-Copy/Decoder-Optimierungen weiter bei 800x480.
- libscreen.so.1 (EXTBIN) exportiert screen_attach_window_buffers, screen_create_buffer, screen_create_window_buffers, screen_set_buffer_property_pv, screen_blit, screen_fill.

## ABT-Firmware-Kennung (ABTUpdate -v am Gerät, 2026-11-30)
- `ABTUpdate for J6 v.4.94 (b:0143)`; Device **DUV610**, HWVersion 0, Mode EXTENDED, BufferSize 256 B.
- ModuleNumber Main, HWIndex 50 (passt zu "H50" auf dem Etikett), Bootloader Version 121101, Application Version 130.
- ABTUpdate liest Update-Daten aus metainfo2.txt (Gerätename/ModuleNumber/HWIndex/Language), Optionen -m -d -n -i -l -s -v. Ein Paket mit DUV610-Komponente ist online bisher nicht gefunden (Suche 2026-11-30 ohne Treffer).

## Nachtrag Logs 2026-11-30 (restest.log, screenshot.bmp, boot.log)
- restest.log: Lauf mit Testbild über /extbin/apps/bin/oem/iv (pattern-1280x720.png) und Lauf mit gles2-gears, beide mit "user timing check ok", 1440x741 total, Rückweg jeweils fertig. Bei jedem screen-cda-Stopp erscheint "omap_vsync_thread - ESRCH" (erwartet).
- screenshot.bmp: 1280x720x32, komplett schwarz. Bestätigt, dass screen die Display-Größe 1280x720 meldete; der Inhalt (iv/gears-Layer) wird vom Screenshot-Tool nicht erfasst. Die Zuschnitt-Aussage stützt sich auf die Displayfotos.
- boot.log: `ABTUpdate -v` erzeugt nach der Ausgabe einen Absturz (signal 11, ip 0x129cbc), vermutlich weil der procman-gestartete ABTUpdate (-s) parallel läuft. Die Ausgabe (DUV610, HWIndex 50, BL 121101, APP 130) kam vorher vollständig. Nicht wiederholen, ohne Not.

## VW-HMI: "DPI" und Skin (2026-12-01)
- Die Original-HMI rendert 800x480 1:1 aufs 800x480-Panel. Layout, Positionen und Schriftgrößen stecken in MIBHMI.jxe (/ifs1, IFS) -> nicht änderbar, also keine DPI-Änderung der VW-Oberfläche möglich.
- Skin liegt in /extbin/apps/hmi/Resources/skin0 (nicht auf der AP-Liste): images.mcf (123 MB, 2383 Bilder), imageidmap.res, Fonts/Default.ttf (830 KB), Data/*.ops/.car/.gca usw. (Fahrzeugbilder/Konfig).
- images.mcf-Format entschlüsselt, Extraktor tools/skin/mcf_extract.py (BGRA8888 / 8-bit, zlib). Bilder austauschbar (Icons, Hintergründe, Fahrzeugbilder), Größe/Position bleiben fix.
- HMI lädt Skin beim Start (vor dem SD-Hook), daher wäre ein Skin-Mod eine persistente Änderung in /extbin mit Backup.
