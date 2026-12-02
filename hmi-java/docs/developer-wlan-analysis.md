# Firmware investigation: Developer mode, SD autorun, WLAN and maintenance access

Date: 2026-11-28. Static inspection only, no radio changes.

## Exact input evidence
- STDF.bin (local filename STDF(2).bin), SHA-256 ca4f7ac7264d6fd604f8339ecbedc5793f901fe39ab61986bd89d59367512caf.
- EXTBIN_APPS.bin, SHA-256 4241058e0d69dfdfaf1b0d7569b5cd42cf8db9c57037d3d6da6e3fbf91d6346c. Gzip TAR.
- Both embedded IFS members successfully decompressed locally with liblzo2: stream starts at header startup_size 0x104; each block has a big-endian 16-bit compressed length and expands to <=65536 bytes. All blocks returned LZO success; expanded lengths match header imagefs_size: delphibin.ifs 367 blocks, 24014636 bytes; vwjxe.ifs 744 blocks, 48737560 bytes. No modification of images. No full filesystem directory verification performed.

## Developer mode
STDF /etc/rc offset 0x10b19 checks /tmp/developer (path at 0x10b21) before conditional delphi.sh execution. Single occurrence of literal path in raw STDF; no literal occurrence in scanned TAR member bytes or both decompressed IFS images, including direct ASCII search. Marker creation still unidentified. Do not equate GEM developer mode with this marker: the diagnostic 5F Developer mode adaptation is documented externally (https://mibwiki.latealways.dev/MQB%20CODING/5F%20-%20Enabling%20Developer%20Mode%20and%20Hidden%20Menu), but whether it creates the marker on this train remains unknown. Do not create marker as a substitute for proving the OEM mechanism; no persistent edits during backup-first phase.

## OEM maintenance network
STDF offsets 0x10849, 0x10862 and 0x108a0 start independent io-pkt instances (default, prefix /dev/d_ugzzf and prefix /dev/d_carplay). btstart (0x39788) mounts devnp-ugzzf-dra74x.so on io-pkt2, and its stop branch explicitly references wlan0, wlan1 and pan0 with SOCK=/dev/d_ugzzf. This establishes stack selection, not live interface status or hardware population. The matching driver exists in EXTBIN_APPS lib/.
- EXTBIN_APPS usr/bin/inetd and usr/bin/telnetd are native ARM QNX ELF files. inetd usage at file offset 0x89c4 accepts an optional config path. telnetd includes login references. Do not assume password/authentication behavior from strings.
- EXTBIN_APPS bin/MediaHandler contains USB Ethernet enable and DHCP/PF marker names at 0x680a0, 0x68128, 0x6816c; ETH_Start_inetd at 0x69da0; inetd and /etc/inetd.conf at 0x69f74 and 0x69f80. This points to USB Ethernet startup, not WLAN startup. Full call graph not proven.
- GEM/VW_V01_Debugging.esd exposes Ethernet and MU IP; GEM/Networking.esd exposes MOD via D-Link; GEM/Wifi.esd exposes internal WiFi module SSID, MAC, IP and connected devices. Menu definitions do not prove actual hardware or permissions.
- STDF pf_wlan.conf (0x1a0c8) includes broad port range macros, default block and additional filtering, including subnet checks. Concurrent and modem profiles also exist. Do not infer port 23 is open on live system; do not disable packet filter.
- STDF /etc/rc contains OEM qconn startup conditional at 0x10ebe; qconnstart at 0x39f48. Not proof it is active and not an SSH substitute.
- No identifiable sshd/dropbear binary by name in TAR listing, nor corresponding literal in decompressed IFS or raw STDF. Other firmware components/live filesystem not inspected, so absence on device not proven.

## Next verification (read-only; after backup or combined with inventory)
Use existing trusted Telnet access to inspect marker existence, current default and WLAN stack interfaces/listeners, and inetd config presence. No new listener, no firewall changes, no interface up/down. QNX documents SOCK for prefixed stacks: https://qnx.com/developers/docs/6.5.0SP1.update/com.qnx.doc.neutrino_utilities/i/io-pkt.html . Prefer authenticated SSH on dedicated maintenance network over exposing an unverified root Telnet service to WiFi. Investigate compatible SSH binary, authentication and interface binding before activation. A separate volatile listener may be feasible; untested. Keep original wired Telnet fallback. Do not expose debug services to general WLAN or Internet.
