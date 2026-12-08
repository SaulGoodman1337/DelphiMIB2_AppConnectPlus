#!/bin/sh
# Host test for aatouch (touch latency + ABT settings): real OEM classes from MIBHMI.jar, no radio.
#   sh test/aatouch/run.sh <dir with MIBHMI.jar>
set -eu
here=$(cd "$(dirname "$0")" && pwd); src=$here/../../src
t=$(mktemp -d); trap 'rm -rf "$t"' EXIT
cp=$1/MIBHMI.jar
javac -nowarn -cp "$cp" -d "$t" $(find "$src/aatouch" "$src/aamedia" "$src/aahmi" -name '*.java') "$here/HostTest.java"
java -cp "$t:$cp" aatouch.HostTest
