#!/bin/sh
# Host test for aakeys (key remapping): real OEM classes from MIBHMI.jar, no radio.
#   sh test/aakeys/run.sh <dir with MIBHMI.jar>
set -eu
here=$(cd "$(dirname "$0")" && pwd); src=$here/../../src
t=$(mktemp -d); trap 'rm -rf "$t"' EXIT
cp=$1/MIBHMI.jar
javac -nowarn -cp "$cp" -d "$t" $(find "$src/aakeys" "$src/aamedia" "$src/aahmi" -name '*.java') "$here/HostTest.java"
java -Dcfg="$here/../../aakeys.cfg" -cp "$t:$cp" aakeys.HostTest
