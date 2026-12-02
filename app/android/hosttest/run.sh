#!/bin/sh
# Host test of the pure-Java parts of the app (no Android SDK needed).
set -eu
here=$(cd "$(dirname "$0")" && pwd); src=$here/../app/src/main/java/de/mib2mods/aafahrzeug
t=$(mktemp -d); trap 'rm -rf "$t"' EXIT
javac -d "$t" "$src/OsmLimit.java" "$here/OsmLimitTest.java" "$src/WsLink.java" "$here/WsLinkTest.java" "$src/RadioFiles.java" "$here/RadioFilesTest.java"
java -cp "$t" de.mib2mods.aafahrzeug.OsmLimitTest
java -cp "$t" de.mib2mods.aafahrzeug.WsLinkTest
java -cp "$t" de.mib2mods.aafahrzeug.RadioFilesTest
