#!/bin/sh
# Host test for aasetup (vehicle settings menu for the AA app): real OEM classes from MIBHMI.jar, no radio.
#   sh test/aasetup/run.sh <dir with MIBHMI.jar>
set -eu
here=$(cd "$(dirname "$0")" && pwd); src=$here/../../src
t=$(mktemp -d); trap 'rm -rf "$t"' EXIT
cp=$1/MIBHMI.jar
javac -nowarn -cp "$cp" -d "$t" $(find "$src" -name '*.java') "$here/HostTest.java"
java -cp "$t:$cp" aasetup.HostTest
