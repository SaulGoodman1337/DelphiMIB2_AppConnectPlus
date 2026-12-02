#!/bin/sh
# Host test for aacar (vehicle values): real OEM DSI/BAP classes from MIBHMI.jar.
#   sh test/aacar/run.sh <dir with MIBHMI.jar>
set -eu
here=$(cd "$(dirname "$0")" && pwd); src=$here/../../src
t=$(mktemp -d); trap 'rm -rf "$t"' EXIT
cp=$1/MIBHMI.jar
javac -nowarn -cp "$cp" -d "$t" $(find "$src/aacar" "$src/aamedia" "$src/aahmi" -name '*.java') "$here/probe/aamedia/ClusterHookProbe.java" "$here/HostTest.java"
java -cp "$t:$cp" aacar.HostTest
