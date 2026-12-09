#!/bin/sh
# Host test for aanotif (notifications + playlist in the MFA) and the dynamic aacar phone lists.
#   sh test/aanotif/run.sh <dir with MIBHMI.jar>
set -eu
here=$(cd "$(dirname "$0")" && pwd); src=$here/../../src
t=$(mktemp -d); trap 'rm -rf "$t"' EXIT
cp=$1/MIBHMI.jar
javac -nowarn -cp "$cp" -d "$t" $(find "$src" -name '*.java') "$here/HostTest.java" "$here/MenuTest.java" "$here/probe/aamedia/ClusterHookAccess.java"
java -cp "$t:$cp" aanotif.HostTest
java -cp "$t:$cp" aacar.MenuTest
