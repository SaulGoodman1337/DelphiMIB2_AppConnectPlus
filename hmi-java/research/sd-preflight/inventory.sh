#!/bin/ksh
# Read-only inventory. Output to stdout; no internal file creation.
# No fdisk, flashctl, mount changes, device writes or HMI restart.
printf 'PK_INVENTORY_BEGIN\n'
if [ -f /tmp/developer ]; then echo PK_DEVELOPER_PRESENT; else echo PK_DEVELOPER_ABSENT; fi
for cmd in mount df ls dd cat wc tar sdtool diskinfo pidin cksum sha256sum split; do
    p=$(command -v "$cmd" 2>/dev/null)
    if [ -n "$p" ]; then printf 'TOOL %s %s\n' "$cmd" "$p"; else printf 'TOOL %s MISSING\n' "$cmd"; fi
done
if command -v mount >/dev/null 2>&1; then echo '--- mounts ---'; mount; fi
if command -v df >/dev/null 2>&1; then echo '--- capacity ---'; df -k; fi
if command -v ls >/dev/null 2>&1; then echo '--- device nodes ---'; ls -l /dev/mmc0* /dev/fs0* /dev/sdc*; fi
# sdtool emmc info is the read-only information command documented for Delphi.
if command -v sdtool >/dev/null 2>&1; then echo '--- eMMC info ---'; sdtool emmc info; fi
printf 'PK_INVENTORY_END\n'
