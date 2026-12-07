#!/bin/sh
# Host test for aawlan: sh test/aawlan/run.sh <dir with MIBHMI.jar, delphi.jar>
set -eu
here=$(cd "$(dirname "$0")" && pwd); src=$here/../../src
t=$(mktemp -d); trap 'rm -rf "$t"' EXIT
javac -nowarn -cp "$1/MIBHMI.jar:$1/delphi.jar" -d "$t" $(find "$src" -name '*.java') "$here/HostTest.java"
java -cp "$t:$1/MIBHMI.jar:$1/delphi.jar" aawlan.HostTest
