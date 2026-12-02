# Bluetooth-Kopplung und PAN (01.12.2026)

## Kopplung weg nach Start ohne Karte
- PhoneServer verwaltet Kopplungen und Link-Keys selbst (HCI_LINK_KEY_REQ_EVT -> BT_linkKeyRsp,
  PERS_SetTrustedDevices), ebenso die WLAN-Netze (WlanTrustedNws).
- Gespeichert wird in der AP-Persistenz (PersistenceManager, /persistence). Die Datenbank lebt im RAM
  und wird beim ordentlichen Herunterfahren auf den eMMC geschrieben. OEM-Werkzeug
  /extbin/apps/bin/PersShell: -f AP-DB schreiben, -v VIP-DB, -b Sicherung auf SD, -d/-e Flash-Schreiben
  aus/an, -r Persistenz loeschen (nie benutzen: -r -d -w -c).
- Folge: Neustart ohne ordentliches Herunterfahren (Absturz, Reset) verliert eine neue Kopplung. Der
  naechste Start kennt nur den alten Key -> "neuen Key bestaetigen" / "Unable to connect". Gleiches
  Muster wie #50 (WLAN-Passwort weg).
- Das Overlay aendert weder Name, Adresse, CoD, SDP noch Keys.
- Fix: btpers.sh, Schalter mods/BT_PERSIST: PersShell -f 3 min nach Start, nach AA-/BT-Ereignissen,
  alle 10 min. Log mods/log/btpers.log, Schnappschuesse mods/log/pers-boot.* und pers-flush.*.

## PAN Teil 2
- Schreiben in den Code des laufenden PhoneServer ueber /proc/<pid>/as scheitert immer mit EFAULT
  ("Server fault on msg pass"). Betrifft auch wlanign (WLAN ohne Zuendung hat nie gewirkt).
  Daten (P1 Tabelle, P3 enabledFunctions) lassen sich schreiben.
- v2: pspatch hook setzt einen Debug-Breakpoint (DCMD_PROC_BREAK) auf 0x31b188 in der Umsetzung
  DSI-Dienst -> ALPS-Funktion (fn 0x31b0cc, ohne PAN-Fall). Bei Treffer: [sp+0x14] |= 0x80000 (PANU),
  wenn [sp+0xc] PAN_NAP/PAN_USER enthaelt, r3 = Ergebnis, pc = 0x31b18c, weiter. Nur Stack und Register.
  TERM entfernt den Breakpoint. aaapp.sh startet den Hook vor P1+P3.
