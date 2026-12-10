#!/bin/sh
# Baut die AndroidAuto-Varianten RC57-AA7B, RC58-AA7C, RC59-AA7D, RC60-AA7E, RC61-AA7F, RC62-AA7G, RC63-AA7H und RC64-AA7I komplett aus Quellen:
#   AndroidAuto.OEM (build-deps/oem, sha256 797264de...)
#     -> RC9-Profiler   (rc6 Identitaet + rc7/rc8 Aufrufstellen + rc9-Blob)      sha 91a82a69...
#     -> RC13-PhoneTrace (rc11-phonetrace)                                       sha c6dfca2f...
#     -> RC19-ZeroCopy  (rc19-zerocopy)                                          sha 379acb02...
#     -> RC57-AA7B, RC58-AA7C, RC59-AA7D, RC60-AA7E                              sha 20993ee6... / f534672c... / 695cebed... / d551c73e...
# Jeder Blob (aa.bin) wird vorher mit build_blob.sh aus aa.c neu gebaut (clang --target=armv7a-none-eabi,
# ld.lld, llvm-objcopy). Die Builder pruefen BLOB_SHA und den sha256 der Eingabe; jede Abweichung bricht ab.
# Der End-Blob von RC57/RC58 ist ARM (-marm). RC9/RC13 enthielten Thumb-Blobs, die werden aber in RC19 und
# RC57/58 komplett ersetzt: aus ihnen bleiben nur die umgebogenen Aufrufstellen im OEM-Teil.
#
#   sh features/aa-rc/build.sh <AndroidAuto.OEM> <Ausgabeordner>
# Ergebnis: <Ausgabe>/AndroidAuto.RC57-AA7B, .RC58-AA7C, .RC59-AA7D, .RC60-AA7E (+ Zwischenstufen in <Ausgabe>/kette)
set -eu
here=$(cd "$(dirname "$0")" && pwd)
oem=$1
out=$2
mkdir -p "$out"
k=$(mktemp -d)
trap 'rm -rf "$k"' EXIT
cp -a "$here/." "$k/"

want() {  # Datei, erwarteter sha256
    got=$(sha256sum "$1" | cut -c1-64)
    [ "$got" = "$2" ] || { echo "FEHLER: $1 sha256 $got, erwartet $2" >&2; exit 1; }
    echo "ok $(basename "$1") $got"
}

want "$oem" 797264def1eb4bc96d3b8adcb63d54c3344d50889f760a23e69b2bc574cb81e0

# Blobs aus Quellen (ueberschreibt die eingecheckten Blobs in der Arbeitskopie)
sh "$k/rc7-pipeline/build_blob.sh" "$k/rc7-pipeline/pipeline.bin"
sh "$k/rc8-config/build_blob.sh" "$k/rc8-config/cfg.bin"
for d in rc9-profiler rc11-phonetrace rc19-zerocopy rc57-aa7b rc58-aa7c rc59-aa7d rc60-aa7e rc61-aa7f rc62-aa7g rc63-aa7h rc64-aa7i; do
    sh "$k/$d/build_blob.sh" "$k/$d"
    echo "blob $d $(sha256sum "$k/$d/aa.bin" | cut -c1-16)"
done

python3 "$k/rc9-profiler/build_rc9.py" "$oem" "$k/o9"
r9=$(find "$k/o9" -name 'AndroidAuto.RC9-Profiler' | head -1)
want "$r9" 91a82a695dc6d55866aa39b4926f817b4a9f354a955581535daa35354ca05779

python3 "$k/rc11-phonetrace/build_rc11.py" "$r9" "$k/o13"
r13=$(find "$k/o13" -name 'AndroidAuto.RC13-PhoneTrace' | head -1)
want "$r13" c6dfca2ffebfd39c9bce7703b3e1f58f609ef35bb15d33a89e5ba363b166f52e

python3 "$k/rc19-zerocopy/build_rc19.py" "$r13" "$k/o19"
r19=$(find "$k/o19" -name 'AndroidAuto.RC19-ZeroCopy' | head -1)
want "$r19" 379acb024747b7ceba9893b36bf9bc682e02ac4e17354e9a33fa2541ed907a89

python3 "$k/rc57-aa7b/build_rc57.py" "$r19" "$k/o57"
python3 "$k/rc58-aa7c/build_rc58.py" "$r19" "$k/o58"
python3 "$k/rc59-aa7d/build_rc59.py" "$r19" "$k/o59"
python3 "$k/rc60-aa7e/build_rc60.py" "$r19" "$k/o60"
python3 "$k/rc61-aa7f/build_rc61.py" "$r19" "$k/o61"
python3 "$k/rc62-aa7g/build_rc62.py" "$r19" "$k/o62"
python3 "$k/rc63-aa7h/build_rc63.py" "$r19" "$k/o63"
python3 "$k/rc64-aa7i/build_rc64.py" "$r19" "$k/o64"
want "$k/o57/mods/bin/aa/AndroidAuto.RC57-AA7B" 20993ee614791da5a81d9464c979f5fb739b5334c34fcb6793b2b5342b687a18
want "$k/o58/mods/bin/aa/AndroidAuto.RC58-AA7C" f534672c568758196572e9c97b64f3e76243a3efe8544e5280d7d21f68b73d6a
want "$k/o59/mods/bin/aa/AndroidAuto.RC59-AA7D" 695cebeddcbfb2525983478e4eb955b07c53a884ddda6605816cbef15836a5fe
want "$k/o60/mods/bin/aa/AndroidAuto.RC60-AA7E" d551c73e627aee3f5fe6af3861b29c358f592ab3563b59936dffc7bc1db5f522
want "$k/o61/mods/bin/aa/AndroidAuto.RC61-AA7F" 0f65bb60bcde3818eb61b79bfca36781c9f05d1afa026f36981831ff94f04daa
want "$k/o62/mods/bin/aa/AndroidAuto.RC62-AA7G" 2911ec09ab0ffca3b0e9fda66113ef3033a1f1a061fc36e7c5395921737edb67
want "$k/o63/mods/bin/aa/AndroidAuto.RC63-AA7H" accb4b7aba3f2712bef72d29a226745b9764886ea99f50e65f13b5d266375530
want "$k/o64/mods/bin/aa/AndroidAuto.RC64-AA7I" 8e2d0c7c61c8f868667884fe0a75e06dccd328b6d562ecce48e1db9accb0730e

cp "$k/o57/mods/bin/aa/AndroidAuto.RC57-AA7B" "$k/o58/mods/bin/aa/AndroidAuto.RC58-AA7C" "$k/o59/mods/bin/aa/AndroidAuto.RC59-AA7D" "$k/o60/mods/bin/aa/AndroidAuto.RC60-AA7E" "$k/o61/mods/bin/aa/AndroidAuto.RC61-AA7F" "$k/o62/mods/bin/aa/AndroidAuto.RC62-AA7G" "$k/o63/mods/bin/aa/AndroidAuto.RC63-AA7H" "$k/o64/mods/bin/aa/AndroidAuto.RC64-AA7I" "$out/"
mkdir -p "$out/kette"
cp "$r9" "$r13" "$r19" "$out/kette/"
echo "fertig: $out/AndroidAuto.RC57-AA7B $out/AndroidAuto.RC58-AA7C $out/AndroidAuto.RC59-AA7D $out/AndroidAuto.RC60-AA7E $out/AndroidAuto.RC61-AA7F $out/AndroidAuto.RC62-AA7G $out/AndroidAuto.RC63-AA7H $out/AndroidAuto.RC64-AA7I"
