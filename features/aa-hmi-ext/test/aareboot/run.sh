#!/bin/sh
# Host test for aareboot: sh test/aareboot/run.sh <dir with MIBHMI.jar>
set -eu
here=$(cd "$(dirname "$0")" && pwd); src=$here/../../src
t=$(mktemp -d); trap 'rm -rf "$t"' EXIT
javac -nowarn -cp "$1/MIBHMI.jar" -d "$t" $(find "$src/aareboot" "$src/aahmi" -name '*.java') "$here/HostTest.java"
mkdir "$t/d"
java -cp "$t:$1/MIBHMI.jar" aareboot.HostTest "$t/d"
