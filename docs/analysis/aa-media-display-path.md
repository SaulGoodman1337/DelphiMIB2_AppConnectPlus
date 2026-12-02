# AA-Titel und Cover im VW-Display – Anzeigeweg (#4, #9)

Stand 30.11.2026. Statische Analyse von H29.319.115 (MIBHMI.jxe SHA-256 8a5bd5fb…7cf152, delphi.jxe 7f2d246e…275d8b,
mit jxe2jar konvertiert) plus Host-Tests. Nichts davon ist am Radio getestet.

## 1. AndroidAuto empfängt keine Medien-Infos
AndroidAuto legt den `MediaPlaybackStatusEndpoint` von libautoreceiver nie an (PR #41), daher schickt das Handy keine
Titel. RC20-Media (`release/rc20-media`) meldet ihn an wie die Navi-/Telefon-Traces und schreibt
`/ramdisk/sdmods/media/now.txt` + `cover0|1`. ABI (libautoreceiver e14aa58d…c92d):

| Was | Befund |
|---|---|
| vtable | 0x1170d8, Slots wie NavigationStatusEndpoint (D1 0x7e3d0, routeMessage 0x7e258, addDiscoveryInfo 0x7d64c) |
| Objekt | 0x1c Byte: ProtocolEndpointBase +0..+0x10, +0x14 Refcount*, +0x18 Callback* |
| Proto-Felder | 1 song +4, 2 artist +8, 3 album +0xc, 4 album_art (bytes) +0x10, 5 playlist +0x14, 6 duration_seconds +0x18, 7 rating +0x1c (Serialize 0xbbed8, Feldnummern-Konstanten 0x100084…) |
| Callback +0xc (Metadaten) | `{song +0, album +0x1c, artist +0x38, art +0x54, playlist +0x70, dur +0x8c, rating +0x90}` (Reihenfolge album vor artist!) |
| Callback +8 (Status) | `{state +0, source +4, seconds +0x20, shuffle +0x24, repeat +0x25, repeat_one +0x26}` |

Damit ist Feld 6 als `duration_seconds` belegt (die frühere Doku ließ das offen).

## 2. Das VW-HMI ignoriert die DSI-Medienattribute
Bekannt (aa-media-metadata.md): `AndroidAutoTarget` abonniert nur DSI-Attribute 1, 6, 2; NowPlaying/PlaybackState/Playposition
sind reine Trace-Methoden. Ohne Java-Code im HMI gibt es also keinen Weg in die Anzeige.

## 3. Erweiterungsweg ohne AP-Dateien: eigenes HMI-Bundle
`runHMI.sh` (AP-geschützt, bleibt unverändert) startet J9 mit
`-Xbootclasspath:/ifs1/delphi.jxe:/ifs1/MIBHMI.jxe:/extbin/apps/hmi/HMI/jar/TestInterface-H29.319.115.jar:…:GEM.jar:bcprov-jdk14.jar`
und `-Dbundles.properties=/extbin/apps/hmi/HMI/config/bundles.properties`.
- `de.vw.mib.osgi.internal.BundleRegistry` liest `Bundle.Name.N`/`Bundle.Activator.N` (N < 150) und die Startlisten.
  Eine unbekannte ID in einer Liste wirft eine BundleException beim Einlesen → die Datei muss exakt stimmen (Installer prüft das).
- `Bundle.Startup.Lateload` startet `StartupManager.startLateloadBundles()` erst nach "GUI ready" in einem eigenen Thread;
  Fehler werden geloggt (`catch BundleException`). Ein `Error` würde Startup-Event 9 auslassen → unser Activator fängt `Throwable`.
- Activator = `org.osgi.framework.BundleActivator` (wie `delphi.osgi.BundleMain`).
- Klassen im TestInterface-Jar werden geladen, wenn die jxe sie nicht enthält (nur neue Pakete, keine OEM-Klassen überschreibbar).
- Weder TestInterface-Jar noch bundles.properties stehen auf der AP-Prüfliste (11 Dateien, siehe ap-protection-ausloeser.md).
Gemeinsames Bundle 77 "AAHmiExt" (Activator `aahmi.Activator`), Komponenten `aamedia.Component` und `aanav.Component`
(Navi-Thread #5), Code in `features/aa-hmi-ext`.

## 4. Kombi: BAP AudioSD CurrentStationInfo (Funktion 21)
`de.vw.mib.bap.mqbab2.audiosd.functions.CurrentStationInfo`: Bei Audio-Komponente 6 (Smartphone-Integration) setzt
`setStationInfoForMirrorLink` nur `primaryInformation = "Android Auto"` mit `pi_Type 72` (bei CarPlay "Apple CarPlay"),
Sekundär/Tertiär leer. Bei USB/BT setzt der OEM-Code Titel `pi 72`, Interpret `si 73`, Album `ti 74`.
Erreichbar über öffentliche APIs: `ASLFrameworkFactory.getASLFrameworkAPI().getServices().getGenericEvents().getEventDispatcher()
.getTarget(1540002)` → `AudioSdTarget.getLogicalControlUnit().getContextDataPool().getStage(21)`.
`Function.setDelegate(BAPStageContext)` und `CurrentStationInfo.process(int)` sind public.

Umsetzung (`aamedia.ClusterHook`): Wrapper um den OEM-`AbstractBAPDataPool`; nur für diese Stage wird der PropertyListener
umhüllt. Er ersetzt ausschließlich einen fertigen Status mit `pi_Type 72` und Text exakt "Android Auto" durch Titel/Interpret/Album
(Typen 72/73/74 wie bei USB). Alles andere geht unverändert durch; der OEM-Code entscheidet weiterhin, wann AA aktiv ist.
`process(-1)` wird über `APIFactory.getThreadSwitchingService().enqueue()` im BAP-Thread angestoßen, nur wenn sich der Text ändert.
Host-Test gegen die echte OEM-Klasse `CurrentStationInfo_Status`: 20 Checks (Radio/CarPlay/USB unverändert, ohne Daten
bleibt "Android Auto", BAPString kürzt auf 70 Zeichen).

## 5. Cover – offen
Kandidaten: `de.vw.mib.asl.internal.kombipictureserver…bap.audiosd` (Bilder ins Active Info Display) und die HMI-Medienansicht
(bei AA meist verdeckt). Nur sinnvoll, wenn das Fahrzeug ein Active Info Display hat. RC20 liefert die Bilddaten schon.

## Build / Tests
- `release/rc20-media`: `sh build_blob.sh .`, `build_rc20.py`, `emu_rc20.py` (34 Checks), `emu_rc19.py` (Regression).
- `features/aa-hmi-ext`: `sh build.sh <jars> <extbin/apps> <out>` (javac -target 8 gegen Foundation-1.1-classes.zip,
  `tools/downgrade.py` → Classfile 48 ohne StackMapTable, Verbot von StringBuilder/invokedynamic),
  `test/aamedia/HostTest.java`, `test/installer_test.sh`.
