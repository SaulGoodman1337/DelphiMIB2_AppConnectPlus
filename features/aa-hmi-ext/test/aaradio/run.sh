#!/bin/sh
# Host test for aaradio: sh test/aaradio/run.sh <dir with MIBHMI.jar>
set -eu
here=$(cd "$(dirname "$0")" && pwd); src=$here/../../src
t=$(mktemp -d); trap 'rm -rf "$t"' EXIT
javac -nowarn -cp "$1/MIBHMI.jar" -d "$t" $(find "$src/aaradio" "$src/aahmi" -name '*.java') "$here/HostTest.java"
java -cp "$t:$1/MIBHMI.jar" aaradio.HostTest
