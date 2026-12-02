# Dropbear SSH über WLAN und USB-Ethernet (SD-Karte, flüchtig)

Stand 30.11.2026. Ziel: SSH-Zugang zum MIB2 Delphi (MST2_EU_VW_P0876D) über den WLAN-Hotspot (`wlan0`), ohne Änderung an Flash, IFS, `/etc` oder `/etc/shadow`. Auf Wunsch des Eigentümers mit Passwort-Login.

**Status:** Cross-Build für QNX 6.5.0 armle-v7 erfolgreich. Die Passwortprüfung, das Startskript und das Entfernen von `SOCK` sind mit einem nativen Linux-Build derselben Quellen getestet. **Auf dem Radio noch nicht getestet.**

## Firmware-Befund (Grundlage)

- Die Firmware enthält kein `sshd`/`dropbear`. Vorhanden sind `inetd`, `telnetd`, `rlogind`, `ftpd`, `qconn` (EXTBIN `usr/bin`). Details: Bericht `SSH-WLAN-Befund.md` im Projektordner.
- WLAN läuft auf einem eigenen io-pkt-Stack: `io-pkt-v6-hc -i2 … prefix=/dev/d_ugzzf` (STDF `/etc/rc`). `btstart` lädt `devnp-ugzzf-dra74x.so`, PhoneServer betreibt Hotspot, `dhcpd` und `pfctl -p /dev/d_ugzzf/dev/pf` mit `pf_wlan*.conf`.
- `pf_wlan.conf` lässt neue TCP-Verbindungen nur aus `192.168.1.0/24` zu (`block in quick on wlan0 proto tcp from ! 192.168.1.0/24 to any flags S/SA`). **Am Radio bestätigt (30.11.2026):** Im Client-Modus (wlan0 = 192.168.151.98/22 im Heim-WLAN) kam ohne Zusatzregel keine Antwort. Deshalb gibt es `ssh-fw.sh`, siehe unten.
- Das SDP-6.5.0-ISO enthält auch ein OpenSSH-`sshd` für armle-v7 (`qnx6/armle-v7/usr/sbin/sshd`, Stand 2010). Wegen der veralteten Algorithmen und der OpenSSL-Abhängigkeit wurde stattdessen Dropbear gebaut.

## Netzwerk-Stacks und Bindung

Das Radio startet drei getrennte io-pkt-Stacks (`/etc/rc`): den Standard-Stack (USB-Ethernet, inetd/Telnet laut MediaHandler), `/dev/d_ugzzf` (WLAN/BT-PAN) und `/dev/d_carplay` (CarPlay-USB-Netz). Ein Socket gehört immer zu genau einem Stack, ausgewählt über `SOCK` beim Start. Deshalb startet `start-ssh.sh` je Stack eine Dropbear-Instanz (`SSH_STACKS=wlan,eth`):

| Instanz | Stack | Standard-Bindung | Alternativen |
|---|---|---|---|
| `wlan` | `SOCK=/dev/d_ugzzf` | Wildcard (`-p 22`): wlan0, wlan1, pan0 | `SSH_BIND=wlan0`: nur aktuelle wlan0-IP |
| `eth` | Standard-Stack, `SOCK` entfernt | alle IPv4-Adressen aus `ifconfig -a` außer `lo*` und `ppp*` | `SSH_ETH_BIND=any`: Wildcard, also inklusive ppp/Mobilfunk |

Für `eth` ist die Standard-Bindung absichtlich keine Wildcard: Ein Mobilfunk-Interface (`ppp*`) läge auf diesem Stack, und SSH soll dort nicht offen sein. Hat USB-Ethernet beim Start keine IP, wird die Instanz übersprungen. Dann startet man das Skript nach dem Einstecken erneut, laufende Instanzen bleiben unberührt. Die `wlan`-Instanz entfernt `SOCK` nach dem Binden aus ihrer Umgebung, damit Login-Shells und `-L`-Weiterleitungen den Standard-Stack nutzen.

## WLAN-Firewall (`ssh-fw.sh`)

PhoneServer lädt die WLAN-Regeln aus `/ramdisk/pf_wlan*.conf` mit `pfctl -p /dev/d_ugzzf/dev/pf`. `ssh-fw.sh` liest die aktiven Filterregeln (`pfctl -sr`) und setzt direkt hinter die scrub-Regeln genau eine Regel `pass in quick on wlan0 proto tcp from any to any port <SSH_PORT> flags S/SA keep state`. Danach lädt es nur die Filterregeln neu (`pfctl -R -f`). pfctl lädt atomar, bei einem Fehler bleiben die OEM-Regeln aktiv. `start-ssh.sh` startet zusätzlich `ssh-fw.sh --loop`: Alle 30 s wird geprüft, ob die Regel noch da ist, etwa nach einem Neuladen durch PhoneServer beim WLAN-Wechsel. `stop-ssh.sh` beendet die Schleife und entfernt die Regel, ein Neustart stellt den OEM-Zustand ohnehin wieder her. Dateien in `/etc` werden nicht geändert. `SSH_FW=0` schaltet das ab. Getestet mit einem pfctl-Mock (Reihenfolge scrub/filter, Idempotenz, erneutes Setzen nach dem Neuladen, Entfernen), am Radio noch nicht. Ob das QNX-`pfctl` die eigene `-sr`-Ausgabe verlustfrei wieder einliest, ist die Hauptunsicherheit. Falls nicht, steht der Fehler in `$RUN/pf.err` und in `net.txt`.

## IP und MAC finden (`netinfo.sh`)

`start-ssh.sh` startet `netinfo.sh --loop` im Hintergrund (eine Instanz, PID in `$RUN/netinfo.pid`). 15 Minuten lang schreibt es alle 30 s `<Karte>/mods/log/net.txt`, ohne `mods/log` stattdessen `ssh/net.txt`. Die Kartenwurzel kommt aus `/ramdisk/sdmods/card` vom SD-Image, sonst aus dem Skriptordner, feste `/sdcN`-Pfade gibt es nicht. Inhalt: eine Kurzfassung (`ssh root@<wlan0-IP>`, MAC von wlan0, Adressen von USB-Ethernet ohne lo/ppp, Status der Dropbear-Instanzen), `ifconfig -a` beider Stacks, Hotspot-Clients aus `/ramdisk/dhcpd.leases` und die lauschenden Sockets. Es werden nur Lesebefehle ausgeführt. `stop-ssh.sh` beendet die Schleife.

Verbinden im Hotspot-Modus: Die Radio-IP ist das Standardgateway, das der Client per DHCP bekommt. Welche Adresse das Radio im AP-Modus hat, ist noch nicht live belegt (in PhoneServer stehen `192.168.1.4` und `192.168.255.1`, `pf_wlan.conf` nennt `192.168.1.0/24`).

## Patch `patches/dropbear-2022.83-mib2.patch`

Basis: Dropbear `DROPBEAR_2022.83` (Commit `a4689e25ec85904b9111f4e96d3994ff17b1c3e6`, MIT-Lizenz). Alle Änderungen hängen an `DROPBEAR_MIB2_PASSFILE` (siehe `localoptions.h`) oder `__QNXNTO__`.

| Datei | Änderung |
|---|---|
| `svr-authpasswd.c` | Ohne `crypt()`/shadow: Das Passwort wird gegen die Datei aus `-Y` geprüft, Format `mib2sha256$<iter>$<salt>$<hash>` mit h1 = SHA256(salt‖pw), hn = SHA256(h(n-1)‖salt‖pw), Vergleich in konstanter Zeit. Ohne `-Y` schlägt jeder Passwort-Login fehl. |
| `runopts.h`, `svr-runopts.c` | neue Option `-Y passfile` |
| `svr-auth.c` | QNX hat kein `/etc/shells`: Jede ausführbare Login-Shell wird akzeptiert. |
| `svr-main.c` | `unsetenv("SOCK")`, nachdem die Listener stehen |
| `gensignkey.c` | Host-Key-Erzeugung ohne `link()` (FAT, `/dev/shmem`): Fallback auch bei ENOSYS/ENOTSUP/EXDEV |
| `sshpty.c` | `<unix.h>` für `openpty()` (statisch aus libc.a) |
| `scpmisc.c` | eigenes `vasprintf()`, fehlt in QNX 6.5.0 libc |

Ergebnis-ELF: ARM EABI5, `Tag_CPU_arch v7`, NEEDED `libsocket.so.3`, `libc.so.3`, wie bei OEM-`telnetd`/`MediaHandler`.

## Build

```sh
# QNX_HOST/QNX_TARGET wie in docs/analysis/qnx-sdk.md; tools/qnx_cc.py aus #8
sh features/ssh-dropbear/build.sh <ausgabeordner> [passwort]
```

Gebaut wurde in der Cloud mit dem **Linux-Host**-Paket desselben ISOs (`qnx_linux_setup.jar`, ntoarmv7-gcc 4.4.2 / Binutils 2.19.1, i386, benötigt `libc6:i386`). Unter Windows funktioniert derselbe Ablauf in einer POSIX-Shell (MSYS/Git-Bash) mit dem Win32-Host-Paket. Das Passwort wird nur als Hash in `<ausgabe>/ssh/password` geschrieben und nie eingecheckt.

SHA-256 des Builds vom 30.11.2026:

| Datei | SHA-256 |
|---|---|
| `dropbear` | `db7831c92d63bac676f721c3d29384f0cf9f3928917a9f1847f52237de0c0e69` |
| `dropbearkey` | `8ec3aef3cab8c15ea2d22d8025b3ed970a4242e9e4fb4a7a918eff19199c9634` |
| `scp` | `5740f6d3075b3a7ad9e138b800ac7d2aea986726f9c588c25a318c38fb94be0e` |

## Nutzung

Siehe `LIESMICH-SD.txt`. Kurz: Den Ordner `ssh/` auf die SD kopieren, den Hotspot einschalten bzw. den USB-Ethernet-Adapter anstecken, aus Telnet `ksh /sdc1/ssh/start-ssh.sh` aufrufen, dann `ssh root@<IP des Radios>`.

## Tests

- Linux-Host (nativer Build derselben gepatchten Quellen): Login mit richtigem Passwort klappt, falsches Passwort und kaputte Passwortdatei werden abgewiesen. Das Startskript wurde mit Mock-`ifconfig` unter dash, bash und mksh geprüft: beide Instanzen, `ppp*` ausgeschlossen, Erkennung bereits laufender Instanzen, Stopp. `SOCK` fehlt in der Login-Shell.
- Fehler aus dem ersten Gerätetest behoben: Das Ziel ist mit `--disable-syslog` gebaut, damit gibt es die Option `-E` nicht ("Invalid option -E"). Die Logs gehen ohne Syslog ohnehin nach stderr. Der native Testbuild nutzt jetzt dieselben configure-Optionen inklusive `--disable-syslog`.
- QNX-Ziel: **offen.** Zu prüfen sind Start, PTY-Shell, `scp`, Host-Key-Erzeugung auf `/ramdisk`, die Firewall und das Verhalten bei Hotspot-Neustart (die IP kann sich ändern, dann neu starten).

## Grenzen

- Laufzeitordner ist `/ramdisk/mib2ssh` (überschreibbar mit `MIB2SSH_RUN`). `/tmp` ist am Radio `/dev/shmem` und erlaubt keine Unterordner (Befund aus dem SD-Overlay-Test). Das SD-Overlay nutzt ebenfalls `/ramdisk`.
- Nicht persistent. Ein Autostart über `delphi.sh` bzw. `/tmp/developer` ist bewusst nicht eingebaut.
- Passwort-Login: Jeder im Hotspot, der das Passwort kennt, hat Root.
- Public-Key-Login liest `~/.ssh/authorized_keys` von root und ist ungetestet.
