#!/bin/sh
# Host test for aaapp (radio side of the AA vehicle app).
#   sh test/aaapp/run.sh <dir with MIBHMI.jar>
set -eu
here=$(cd "$(dirname "$0")" && pwd); src=$here/../../src
t=$(mktemp -d); trap 'rm -rf "$t"' EXIT
cp=$1/MIBHMI.jar
javac -nowarn -cp "$cp" -d "$t" $(find "$src/aaapp" "$src/aaradio" "$src/aasound" "$src/aasetup" "$src/aanotif" "$src/aacar" "$src/aakeys" "$src/aamedia" "$src/aahmi" -name '*.java') "$here/HostTest.java"
java -cp "$t:$cp" aaapp.HostTest
