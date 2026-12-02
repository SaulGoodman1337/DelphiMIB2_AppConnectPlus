# fs0 NOR dump from the owner's unit (2026-11-28)

Input: `fs0.bin` from the owner (`cat /dev/fs0`). Size 33,554,432 bytes (32 MiB), SHA-256
`ac68b359fb16b8644fa7074ac2a3ff01ac911394a18b0d920bb807cc315d7daa`. Stored in this private repo as [dumps/fs0.bin](../dumps/README.md) at the owner's request.

## Layout (derived by matching the LFS partition images)
| Offset | Size | Partition | Compared with `firmware/*.bin` |
|---|---|---|---|
| 0x0000000 | 0x020000 | IPL | identical except 1 byte at +0x8000 (0xff -> 0x0f) |
| 0x0020000 | 0x010000 | BOOT1 | identical except first byte 0xff -> 0x0f |
| 0x0030000 | 0x010000 | BOOT2 | same |
| 0x0040000 | 0x280000 | VIP1 | same |
| 0x02c0000 | 0x280000 | VIP2 | same |
| 0x0540000 | 0x080000 | DIAG | same |
| 0x05c0000 | 0x5a0000 | EMB | same |
| 0x0b60000 | 0xa80000 | STDB | same |
| 0x15e0000 | 0x9a0000 | STDF | flash filesystem: all original file contents present, blocks relocated; additions below |
| 0x1f80000 | 0x080000 | HOME | flash filesystem: header shows "STD2Nav_EU_VW AP_20180913_SOP2-VW" (the LFS image shows SOP4.1 2019-12-12) plus small runtime files |

The partition sizes add up to exactly 32 MiB. The single 0x0f byte at each image start is consistent with a per-partition
"valid" marker programmed after flashing; this is inferred, not proven. The executable partitions are otherwise byte-identical
to the LFS images, so the unit runs the same software the overlay is built against.

## STDF additions (community D-Link patch)
- `inetd.conf`: ftp, telnet and rlogin as root (`/extbin/apps/usr/bin/{ftpd,telnetd,rlogind}`).
- A USB-Ethernet start script (D-Link/ASIX/SMSC/ADMtek/Moschip): `devn-<type>.so`, then `dhcp.client -i en0`, then `inetd /etc/inetd.conf`.
- `passwd`: `root::0:0::/ffs/home:/bin/ksh`, i.e. **root without a password**. `ftpuser` is uid 0 too.
- `emmcstart.back` plus appended lines: `touch /tmp/developer`, the `/dev/shmem/home/root` copy, `dbg_input_yes` and `ethernet_yes`.
  **This is the origin of `/tmp/developer`:** on this unit the `/etc/rc` SD autorun (`/sdc1/delphi.sh`) is armed at every boot.
  The exact mapping of the appended lines to `emmcstart` vs `emmcstart.back` is not decoded yet (flash filesystem extents).
- HOME holds `ethernet_yes` and `dbg_input_yes` markers.

inetd starts only when a supported USB-Ethernet adapter is found, but it then listens on all interfaces.
Note for the owner: treat the radio as having an open root shell whenever the adapter is plugged in.

## Relevance to ProjectionKeys
- The software base matches H29.319.115, so the 0.10 overlay build applies.
- SD autorun is active, but `/etc/rc` runs it after procman has already started the HMI. It still cannot load the overlay, though it
  is usable for scripted tests and as an alternative to typing commands over Telnet.
