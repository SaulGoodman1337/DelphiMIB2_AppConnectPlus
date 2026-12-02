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
javac -source 8 -target 8 -nowarn -Xlint:-options \
  -bootclasspath "$apps/J9/lib/jclFoundation11/classes.zip" \
  -cp "$jars/MIBHMI.jar:$jars/delphi.jar" -d "$cls" \
  $(find "$here/src" -name '*.java')
python3 "$here/tools/downgrade.py" $(find "$cls" -name '*.class') >/dev/null
mkdir -p "$out/mods/hmi-ext"
python3 "$here/tools/package.py" "$oemjar" "$oemprops" "$cls" "$out/mods/hmi-ext"
cp "$here/installer/"*.sh "$here/installer/LIESMICH-hmi-ext.txt" "$out/mods/hmi-ext/"
cp "$here/aanav.cfg" "$out/mods/aanav.cfg"   # optional nav settings (aanav reads <card>/mods/aanav.cfg)
cp "$here/aacar.cfg" "$out/mods/aacar.cfg"   # vehicle values logger/MFA page (aacar reads <card>/mods/aacar.cfg)
cp "$here/aakeys.cfg" "$out/mods/aakeys.cfg" # key logger/remapping (aakeys reads <card>/mods/aakeys.cfg)
cp "$here/README-aanav-DE.md" "$here/README-aacar-DE.md" "$here/README-aakeys-DE.md" "$out/mods/hmi-ext/"
