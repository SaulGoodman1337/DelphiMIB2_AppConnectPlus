#!/bin/sh
# Builds the shared HMI extension bundle for H29.319.115 (MIB2 Delphi P0879D).
#   sh build.sh <dir with MIBHMI.jar, delphi.jar> <extbin/apps root of the OEM firmware> <out dir>
# MIBHMI.jar/delphi.jar: jxe2jar output of /ifs1/MIBHMI.jxe and delphi.jxe (compile classpath only).
set -eu
here=$(cd "$(dirname "$0")" && pwd)
jars=$1; apps=$2; out=$3
oemjar=$apps/hmi/HMI/jar/TestInterface-H29.319.115.jar
oemprops=$apps/hmi/HMI/config/bundles.properties
cls=$(mktemp -d); trap 'rm -rf "$cls"' EXIT
# Bootclasspath: J9-classes.zip der Firmware, falls vorhanden; sonst --release 8 (JDK-API, reicht fuer den Quelltext).
bootcp="$apps/J9/lib/jclFoundation11/classes.zip"
if [ -f "$bootcp" ]; then boot="-source 8 -target 8 -bootclasspath $bootcp"; else boot="--release 8"; fi
# shellcheck disable=SC2086
javac -encoding UTF-8 $boot -nowarn -Xlint:-options \
  -cp "$jars/MIBHMI.jar:$jars/delphi.jar" -d "$cls" \
  $(find "$here/src" -name '*.java')
python3 "$here/tools/downgrade.py" $(find "$cls" -name '*.class') >/dev/null
# SD layout 03.12. (docs/sd-karte-struktur.md): programs in mods/bin, settings in mods/config
B="$out/mods/bin/hmi-ext"; C="$out/mods/config"
mkdir -p "$B" "$C"
python3 "$here/tools/package.py" "$oemjar" "$oemprops" "$cls" "$B"
cp "$here/installer/"*.sh "$here/installer/LIESMICH-hmi-ext.txt" "$B/"
# Einzige Quelle der HMI-cfgs (aanav, aacar, aakeys, aatouch, aasound, aanotif, aasetup) ist dieser Ordner;
# sd-karte/mods/config enthält sie seit 10.12.2026 nicht mehr (waren identische, hier überschriebene Kopien).
cp "$here/aanav.cfg" "$C/aanav.cfg"   # optional nav settings (read from mods/config, fallback mods/)
cp "$here/aacar.cfg" "$C/aacar.cfg"   # vehicle values logger/MFA page
cp "$here/aakeys.cfg" "$C/aakeys.cfg" # key logger/remapping
cp "$here/aatouch.cfg" "$C/aatouch.cfg" # touch latency + ABT settings
cp "$here/aasound.cfg" "$C/aasound.cfg" # sound menu for the AA app
cp "$here/aanotif.cfg" "$C/aanotif.cfg" # notifications + playlist in the MFA
cp "$here/aasetup.cfg" "$C/aasetup.cfg" # vehicle settings menu for the AA app
cp "$here/README-aanav-DE.md" "$here/README-aacar-DE.md" "$here/README-aakeys-DE.md" "$here/README-aatouch-DE.md" "$here/README-aasound-DE.md" "$here/README-aanotif-DE.md" "$here/README-aasetup-DE.md" "$B/"
