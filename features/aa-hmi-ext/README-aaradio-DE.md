# aaradio v3 – Mittelwelle und Favoriten = VW-Speicherplätze (04.12.2026)

Gehört zu RC52-AA6W (/mnt/project-files/rc52-aa6w). Nur Quelle, das Jar baut der HMI-Thread
(Basis offizielles Jar 4d06575a). Host-Test 24/24 gegen MIBHMI.jar, Klassenversion nach downgrade.py 48,
kein StringBuilder/invokedynamic.

Neu gegenüber v2:
- `/ramdisk/sdmods/aa_radio.list`: UKW **und** AM (AmFmStationListAM.currentAmStationList).
- `/ramdisk/sdmods/aa_radio.fav`: belegte VW-Speicherplätze UKW + AM
  (AmFmPresetApi.getList(1/0).getPresets(), nur lesen), alle 2 s, nur bei Änderung.
- `tune <kHz>` auch für AM: activateWaveband(0), Frequenz als kHz-Text ("1440") an den
  Sprachweg 1073743036 (StateAmFmActive: AM = Integer.valueOf, UKW = Float * 1000).
- `fav <kHz>`: wartet, bis der VW-Sender wirklich diese Frequenz hat (max. 6 s), dann
  1073743012 an ASL_RADIO_HSMTARGET_AMFM (setFreezedStation(aktueller Sender), wie langer Druck
  auf eine Speichertaste) und 1073743071 ASL_RADIO_STORE_CURRENT_STATION_PRESET mit int0 = erster
  freier Speicherplatz an AmFmPresetApi.getTarget(). Alle belegt -> Log, nichts überschrieben.
- `unfav <kHz>`: 1073743004 ASL_RADIO_DELETE_PRESET, int0 = Band (0 AM, 1 UKW), int1 = Index,
  für jeden Speicherplatz mit dieser Frequenz.
Alle Events laufen im Thread des Radio-Ziels (sendSafe), nichts greift direkt in Persistenz/DSI.

Log hmi-ext.log: `aaradio v3 running`, `presets <n>`, `store preset <kHz> on index <i>`,
`delete preset <kHz> count=<n>`, `tune 1440 context=1 waveband=0`.
