#!/bin/sh
# Hosttest fuer Starter v7: Pfade in ein Temp-Verzeichnis umgebogen, exec -> Ausgabe.
# Aufruf: sh mock_starter_v7.sh   (Exit 0 = alle Faelle OK)
set -u
HERE=$(cd "$(dirname "$0")" && pwd)
T=$(mktemp -d); trap 'rm -rf "$T"' EXIT
fail=0
mk() { # Starter mit umgebogenen Pfaden erzeugen
    sed -e "s#/extbin/apps/bin/AndroidAuto.oem#$T/oem/AndroidAuto.oem#" \
        -e "s#/ramdisk/sdmods#$T/ram#" -e "s#/ramdisk#$T#" \
        -e "s#for SD in /sdc1 /sdc2#for SD in $T/sdc1#" -e "s#waitfor /sdc1 5#true#" -e "s#waitfor .* 5#true#" \
        -e 's#exec \(\$[A-Z]*[^ ]*\) "\$@"#echo "EXEC \1 LD=${LD_LIBRARY_PATH:-}"; exit 0#' \
        "$HERE/AndroidAuto.starter" > "$T/starter"
}
setup() {
    rm -rf "$T/sdc1" "$T/ram" "$T/oem"; mkdir -p "$T/sdc1/mods/aa/lib" "$T/sdc1/mods/starter" "$T/oem"
    : > "$T/sdc1/mods/ENABLE_AA"; : > "$T/sdc1/mods/AA_RC17"
    head -c 494301 /dev/zero > "$T/sdc1/mods/aa/AndroidAuto.RC17-Latency"
    head -c 1621327 /dev/zero > "$T/sdc1/mods/aa/lib/libautoreceiver.so.1.v7"
    head -c 1621327 /dev/zero > "$T/sdc1/mods/aa/lib/libautoreceiver.so.1.v6"
}
check() { # name, erwartetes Muster
    out=$(env -u LD_LIBRARY_PATH sh "$T/starter" 2>&1)
    case "$out" in *$2*) echo "OK   $1: $out" ;; *) echo "FAIL $1: $out (erwartet $2)"; fail=1 ;; esac
}
mk
setup;                                   check "ohne AA_PROTO" "ram/AndroidAuto LD="
[ ! -e "$T/ram/lib" ] && echo "OK   ohne AA_PROTO: keine Bibliothek im RAM" || { echo FAIL lib; fail=1; }
setup; : > "$T/sdc1/mods/AA_PROTO";      check "AA_PROTO leer -> 1.7" "LD=$T/ram/lib"
[ "$(cat "$T/ram/proto")" = 1.7 ] && echo "OK   proto=1.7" || { echo FAIL proto; fail=1; }
check "procman-Neustart behaelt Bibliothek" "LD=$T/ram/lib"
setup; printf "6\r\n" > "$T/sdc1/mods/AA_PROTO"; check "AA_PROTO=6 (CRLF)" "LD=$T/ram/lib"
[ "$(cat "$T/ram/proto")" = 1.6 ] && echo "OK   proto=1.6" || { echo FAIL proto6; fail=1; }
setup; : > "$T/sdc1/mods/AA_PROTO"; head -c 100 /dev/zero > "$T/sdc1/mods/aa/lib/libautoreceiver.so.1.v7"
check "falsche Bibliotheksgroesse -> OEM-Bibliothek" "ram/AndroidAuto LD="
setup; rm "$T/sdc1/mods/ENABLE_AA"; : > "$T/sdc1/mods/AA_PROTO"
check "ohne ENABLE_AA -> OEM ohne Bibliothek" "oem/AndroidAuto.oem LD="
exit $fail
