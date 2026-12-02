# SSH über WLAN (wlan0) – Firmware-Befund

Stand 30.11.2026. Nur statische Analyse von STDF.bin und EXTBIN_APPS.bin (MST2_EU_VW_P0876D), nichts am Gerät ausgeführt oder geändert. Ergänzt `mib2patch/docs/developer-wlan-analysis.md`.

## Ergebnis

Kein SSH in der Firmware. Es gibt weder `sshd` noch `dropbear`, auch keine Konfiguration und keinen Startpfad dafür. SSH lässt sich also nicht einfach einschalten, man muss es nachrüsten.

## Was eingebaut ist

| Dienst | Fundstelle | Aktivierung | Bewertung |
|---|---|---|---|
| telnetd, rlogind, ftpd über inetd | EXTBIN `usr/bin/` | MediaHandler `ETH_Start_inetd` mit `/etc/inetd.conf`, Flags `/home/root/ethernet_yes`, `ethernet_vag_yes`, `ethernet_pf_yes` | an USB-Ethernet gekoppelt, nicht an WLAN; unverschlüsselt |
| qconn (QNX-Momentics-Agent, Port 8000) | EXTBIN `usr/bin/qconn`, STDF `/etc/rc` (0x10ebe), `qconnstart` (0x39f48) | persistente Datei `/home/root/qconn_yes` → `qconn &` beim Boot | **ohne Authentisierung**, Root-Rechte, lauscht auf allen Interfaces des Default-Stacks. Kein SSH-Ersatz, nicht empfohlen |
| SD-Autorun | STDF `/etc/rc` (0x10b19) | `/tmp/developer` + `/sdc1/delphi.sh` | wer `/tmp/developer` anlegt, ist weiter offen |
| login/passwd/shadow | EXTBIN `usr/bin/login`, `passwd` | – | Basis für Passwort-Login, nicht nötig für Key-Auth |

Kein `/etc/inetd.conf` in STDF gefunden (kein Literal „inetd“ im Roh-Image). Wo die Datei auf dem Gerät liegt, muss live geprüft werden.

## WLAN-Architektur

- WLAN läuft auf einem **eigenen Netzwerk-Stack**: `io-pkt-v6-hc -i2 … prefix=/dev/d_ugzzf` in `/etc/rc`. `btstart start` lädt `devnp-ugzzf-dra74x.so` (ALPS-BT/WLAN-Kombimodul) in diesen Stack, `btstart stop` baut `wlan0`, `wlan1`, `pan0` ab.
- PhoneServer steuert das WLAN: Hotspot (AP-Modus) und Client-Modus, `dhcpd` mit `/ramdisk/dhcpd.leases`, IP-Strings `192.168.1.4`, `192.168.255.1`. Er kopiert `pf_wlan*.conf` nach `/ramdisk` und lädt sie mit `pfctl -p /dev/d_ugzzf/dev/pf`. Der String „HW NOT configured ONLINE/WLAN“ deutet darauf hin, dass WLAN per Codierung/Variante abgeschaltet sein kann.
- Firewall `pf_wlan.conf` (STDF 0x1a0c8): Standard `block on wlan0 all`, danach aber `pass in on wlan0 proto {tcp,udp} … port 1:65535` und als Ausnahme `block in quick … from ! 192.168.1.0/24 … flags S/SA`. Nach dem Regeltext dürfen also TCP-Verbindungen aus dem Hotspot-Netz 192.168.1.0/24 auf jeden Port. Das ist aus dem Text abgeleitet und nicht live geprüft.

**Folgerung für die Bindung an wlan0:** Ein Prozess, der mit `SOCK=/dev/d_ugzzf` gestartet wird, sieht nur den WLAN/BT-Stack (wlan0, wlan1, pan0) und weder USB-Ethernet noch den Default-Stack. Ein SSH-Server lässt sich damit sauber auf WLAN beschränken, zusätzlich mit `-p <wlan0-IP>:22`. Eine Firewall-Änderung ist nach dem Regeltext dafür nicht nötig.

## Offen (nur live prüfbar, read-only über die bestehende Telnet-Verbindung)

```sh
SOCK=/dev/d_ugzzf ifconfig -a          # wlan0 vorhanden? IP?
SOCK=/dev/d_ugzzf netstat -an          # Listener auf dem WLAN-Stack
pidin ar | grep -E "io-pkt|PhoneServer|dhcpd|inetd|qconn"
ls -la /home/root/ /tmp/developer
cat /etc/inetd.conf
ls /dev/ptyp* | head                   # PTYs für eine SSH-Shell
```

Ist `wlan0` nicht vorhanden, wenn der Hotspot im Menü eingeschaltet ist, dann ist das Modul nicht bestückt oder nicht codiert, und der WLAN-Weg entfällt.

## Empfohlener Weg zum Nachrüsten (noch nicht umgesetzt)

1. **Dropbear** (klein, bringt die Krypto selbst mit und braucht kein OpenSSL) mit `tools/qnx_cc.py` (Branch `qnx-sdk-toolchain-check`, ntoarmv7-gcc 4.4.2) statisch gegen libc bauen. Alternativ prüfen, ob die SDP-6.5.0-ISO ein armle-v7-`sshd` mitbringt. Die ISO konnte ich hier nicht durchsuchen, das steht noch aus.
2. Flüchtig von SD-Karte starten, nichts im Flash ändern:
   `SOCK=/dev/d_ugzzf /sdc1/ssh/dropbear -F -E -s -g -p <wlan0-IP>:22 -r /sdc1/ssh/hostkey -D /sdc1/ssh`
   (`-s`/`-g`: kein Passwort-Login, nur Public Key). Manuell aus Telnet starten oder über `delphi.sh`, falls `/tmp/developer` gesetzt ist.
3. Nur `authorized_keys` (öffentlicher Schlüssel) auf die Karte legen, keine privaten Schlüssel ins Repo. Host-Key einmalig erzeugen und auf der Karte lassen.
4. Telnet über USB-Ethernet bleibt als Rückfallweg erhalten. qconn nicht aktivieren.
5. Erst nach erfolgreichem Test über Persistenz nachdenken (separate Freigabe).

AP Protection: nicht betroffen. Es wird keine OEM-Datei geändert, das Binary liegt nur auf der SD-Karte.
