#!/bin/sh
# Dongle-Update gegen das ECHTE swupdate 2025.05 (wie im Dongle-Image, buildroot 52ee2f5), ohne Dongle.
# Prueft den Weg der App: DongleHttp.upload (Code aus FlashService.dongle) -> POST /upload ->
# swupdate installiert -> U-Boot-Env (bootpart, upgrade_available, bootlimit, ab_try).
# Nicht Teil von run.sh (baut swupdate aus den Quellen, ~1 min). Erster Lauf 10.12.2026: gruen.
# Abhaengigkeiten (Ubuntu): libconfig-dev libjson-c-dev libubootenv-dev libubootenv-tool libssl-dev zlib1g-dev
# Aufruf: sh swupdate-real.sh [sw-description]   (Standard: Submodul dongle/buildroot, Board aaw1-cs317)
# Optional: SWU=<Release-.swu> prueft zusaetzlich ein echtes Release im Trockenlauf (-n).
set -eu
here=$(cd "$(dirname "$0")" && pwd)
src=$here/../app/src/main/java/de/mib2mods/aafahrzeug
SD=${1:-$here/../../../dongle/buildroot/external/board/aaw1-cs317/sw-description}
W=$(mktemp -d); trap 'pkill -f "swupdate.*-p 18090" 2>/dev/null; rm -rf "$W"' EXIT
git clone -q --depth 1 -b 2025.05 https://github.com/sbabic/swupdate.git "$W/swu" 2>/dev/null
cat > "$W/swu/.config" <<C
CONFIG_HW_COMPATIBILITY=y
CONFIG_HW_COMPATIBILITY_FILE="$W/hwrevision"
CONFIG_SW_VERSIONS_FILE="$W/sw-versions"
CONFIG_SOCKET_CTRL_PATH="$W/ctrl"
CONFIG_SOCKET_PROGRESS_PATH="$W/prog"
CONFIG_UBOOT=y
CONFIG_UBOOT_FWENV="$W/fw_env.config"
CONFIG_UBOOT_DEFAULTENV="$W/u-boot-initial-env"
CONFIG_BOOTLOADER_DEFAULT_UBOOT=y
CONFIG_BOOTLOADERHANDLER=y
CONFIG_WEBSERVER=y
CONFIG_MONGOOSE=y
CONFIG_SSL_IMPL_OPENSSL=y
CONFIG_HASH_VERIFY=y
CONFIG_GUNZIP=y
CONFIG_LIBCONFIG=y
CONFIG_PARSERROOT=""
CONFIG_RAW=y
C
(cd "$W/swu" && make olddefconfig >/dev/null 2>&1 \
  && for k in LUA MTD CFI UBIVOL UBIATTACH DISKPART DISKFORMAT ARCHIVE; do sed -i "s/^CONFIG_$k=y/# CONFIG_$k is not set/" .config; done \
  && make olddefconfig >/dev/null 2>&1 && make -j"$(nproc)" >"$W/build.log" 2>&1) || { tail -20 "$W/build.log"; exit 1; }
echo "aaw1-cs317 1.0" > "$W/hwrevision"
dd if=/dev/zero of="$W/env.bin" bs=1k count=64 2>/dev/null
printf '%s 0x0 0x8000\n%s 0x8000 0x8000\n' "$W/env.bin" "$W/env.bin" > "$W/fw_env.config"
printf 'bootpart=1\nupgrade_available=0\nbootcount=0\nbootlimit=5\n' > "$W/u-boot-initial-env"
dd if=/dev/zero of="$W/p1.img" bs=1M count=4 2>/dev/null; cp "$W/p1.img" "$W/p2.img"
# Test-.swu aus der echten sw-description (Geraete auf Dateien umgebogen), Inhalt 3 MiB Zufall, gzip wie swugenerator
python3 - "$SD" "$W" <<'P'
import sys,os,zlib,hashlib
sd,w=open(sys.argv[1]).read(),sys.argv[2]
raw=os.urandom(3<<20); open(w+'/raw','wb').write(raw)
c=zlib.compressobj(6,zlib.DEFLATED,31); comp=c.compress(raw)+c.flush()
sd=sd.replace('filename = "rootfs.ext4";','filename = "rootfs.ext4.zlib";\n sha256 = "%s";'%hashlib.sha256(comp).hexdigest())
sd=sd.replace('/dev/mmcblk0p1',w+'/p1.img').replace('/dev/mmcblk0p2',w+'/p2.img')
def hdr(n,size,ino):
    n=n.encode()+b'\0'; h=b'070701'+b''.join(('%08X'%v).encode() for v in (ino,0o100644,0,0,1,0,size,0,0,0,0,len(n),0))
    b=h+n; return b+b'\0'*((4-len(b)%4)%4)
out=b''
for i,(n,d) in enumerate([('sw-description',sd.encode()),('rootfs.ext4.zlib',comp)],1): out+=hdr(n,len(d),i)+d+b'\0'*((4-len(d)%4)%4)
out+=hdr('TRAILER!!!',0,0); out+=b'\0'*((512-len(out)%512)%512); open(w+'/test.swu','wb').write(out)
P
mkdir -p "$W/www" "$W/cls"
javac -d "$W/cls" "$src/DongleHttp.java" "$here/RealSwupdateUpload.java" 2>&1 | grep -v Picked || true
fails=0
(cd "$W" && setsid "$W/swu/swupdate" -v -H aaw1-cs317:1.0 -e stable,part2 -w "-r $W/www -p 18090" > "$W/swu.log" 2>&1 &)
sleep 2
java -cp "$W/cls" de.mib2mods.aafahrzeug.RealSwupdateUpload "$W/test.swu" 18090 2>&1 | grep -v Picked || fails=$((fails+1))
sleep 1
grep -q "SWUPDATE successful" "$W/swu.log" && echo "ok   swupdate: SWUPDATE successful" || { echo "FAIL swupdate"; grep ERROR "$W/swu.log"; fails=$((fails+1)); }
env=$(fw_printenv -c "$W/fw_env.config" 2>/dev/null)
for kv in bootpart=2 upgrade_available=1 bootlimit=3 ab_try=2; do
    echo "$env" | grep -qx "$kv" && echo "ok   env $kv" || { echo "FAIL env $kv"; fails=$((fails+1)); }
done
cmp -s -n 3145728 "$W/raw" "$W/p2.img" && echo "ok   Slot 2 enthaelt das Image" || { echo "FAIL Slot 2"; fails=$((fails+1)); }
cmp -s -n 3145728 "$W/p1.img" /dev/zero && echo "ok   Slot 1 unberuehrt" || { echo "FAIL Slot 1 veraendert"; fails=$((fails+1)); }
if [ -n "${SWU:-}" ]; then
    pkill -f "swupdate.*-p 18090"; sleep 1
    (cd "$W" && setsid "$W/swu/swupdate" -n -v -H aaw1-cs317:1.0 -e stable,part2 -w "-r $W/www -p 18090" > "$W/swu2.log" 2>&1 &)
    sleep 2
    java -cp "$W/cls" de.mib2mods.aafahrzeug.RealSwupdateUpload "$SWU" 18090 2>&1 | grep -v Picked || fails=$((fails+1))
    sleep 1; grep -q "SWUPDATE successful" "$W/swu2.log" && echo "ok   Release $(basename "$SWU") (Trockenlauf)" || { echo "FAIL Release"; fails=$((fails+1)); }
fi
echo "---"; [ $fails -eq 0 ] && echo "swupdate-real: alles gruen" || echo "swupdate-real: $fails Fehler"
exit $fails
