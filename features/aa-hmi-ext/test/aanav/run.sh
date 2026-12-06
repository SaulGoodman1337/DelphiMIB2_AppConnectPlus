#!/bin/sh
# Host tests for aanav: pure parser/mapper against real device logs, then the
# component loop (nav.log tail, arbitration, ASL writes) against stub OEM classes.
set -eu
here=$(cd "$(dirname "$0")" && pwd); src=$here/../../src/aanav
t=$(mktemp -d); trap 'rm -rf "$t"' EXIT
javac -nowarn -d "$t/a" "$src/Guidance.java" "$src/Pb.java" "$src/Mapper.java" "$src/Config.java" "$src/GpsSpeed.java" "$here/HostTest.java"
java -cp "$t/a" aanav.HostTest "$here/data" | grep -v '^ok'
javac -nowarn -d "$t/b" $(find "$here/stubs" -name '*.java') $(ls "$src"/*.java | grep -v -e /Probe.java -e /Leave.java)
java -cp "$t/b" aanav.ComponentTest | grep -v '^ok' | grep -v '^LOG' | grep -v '^\['
