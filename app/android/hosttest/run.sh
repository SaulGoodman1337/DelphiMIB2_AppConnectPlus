#!/bin/sh
# Host test of the pure-Java parts of the app (no Android SDK needed).
set -eu
here=$(cd "$(dirname "$0")" && pwd); src=$here/../app/src/main/java/de/mib2mods/aafahrzeug
t=$(mktemp -d); trap 'rm -rf "$t"' EXIT
javac -d "$t" "$src/OsmLimit.java" "$here/OsmLimitTest.java" "$src/OsmTiles.java" "$here/OsmTilesTest.java" "$src/ReverseBridge.java" "$here/ReverseBridgeTest.java" "$src/WsLink.java" "$here/WsLinkTest.java" "$src/RadioFiles.java" "$here/RadioFilesTest.java" \
  "$src/DirectTransport.java" "$here/DirectTransportTest.java" "$src/RadioFinder.java" "$here/RadioFinderTest.java" "$src/HereTiles.java" "$here/HereTilesTest.java" "$src/HereGate.java" "$here/HereGateTest.java" "$src/HereCellCache.java" "$here/HereCellCacheTest.java" "$src/CarGate.java" "$here/CarGateTest.java" \
  "$src/update/UpdateLogic.java" "$here/UpdateLogicTest.java" "$src/BackupState.java" "$here/BackupStateTest.java" \
  "$src/DongleHttp.java" "$here/DongleHttpTest.java" "$src/GpsStale.java" "$here/GpsStaleTest.java"
java -cp "$t" de.mib2mods.aafahrzeug.OsmLimitTest
java -cp "$t" de.mib2mods.aafahrzeug.OsmTilesTest
java -cp "$t" de.mib2mods.aafahrzeug.HereTilesTest
java -cp "$t" de.mib2mods.aafahrzeug.HereGateTest
java -cp "$t" de.mib2mods.aafahrzeug.HereCellCacheTest
java -cp "$t" de.mib2mods.aafahrzeug.CarGateTest
java -cp "$t" de.mib2mods.aafahrzeug.ReverseBridgeTest
java -cp "$t" de.mib2mods.aafahrzeug.WsLinkTest
java -cp "$t" de.mib2mods.aafahrzeug.RadioFilesTest
java -cp "$t" de.mib2mods.aafahrzeug.UpdateLogicTest
java -cp "$t" de.mib2mods.aafahrzeug.BackupStateTest
java -cp "$t" de.mib2mods.aafahrzeug.DongleHttpTest
java -cp "$t" de.mib2mods.aafahrzeug.GpsStaleTest
# WLAN-Direktverbindung gegen das echte aaappd v3 (fuer den Host gebaut)
gcc -O2 -w -o "$t/aaappd" "$here/../../radio/aaappd/aaappd.c"
mkdir "$t/d"
java -cp "$t" de.mib2mods.aafahrzeug.DirectTransportTest "$t/aaappd" "$t/d"
# Fund des Radios ohne Tunnel (Beacon + Scan, ab 1.0.41) gegen dasselbe aaappd
java -cp "$t" de.mib2mods.aafahrzeug.RadioFinderTest "$t/aaappd" "$t/d"
