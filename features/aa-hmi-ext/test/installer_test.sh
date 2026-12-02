#!/bin/sh
# Host test of install/uninstall against a copy of the OEM HMI directory.
set -u
pkg=$1; apps=$2
t=$(mktemp -d); trap 'rm -rf "$t"' EXIT
mkdir -p $t/extbin/apps/hmi/HMI/jar $t/extbin/apps/hmi/HMI/config $t/card/mods
cp $apps/hmi/HMI/jar/TestInterface-H29.319.115.jar $t/extbin/apps/hmi/HMI/jar/
cp $apps/hmi/HMI/config/bundles.properties $t/extbin/apps/hmi/HMI/config/
cp -r $pkg/mods/bin/hmi-ext $t/card/mods/
export HMI_TEST_ROOT=$t
H=$t/extbin/apps/hmi/HMI; S=$t/card/mods/hmi-ext
fail() { echo "FAILED: $*"; exit 1; }
sh $S/install-hmi-ext.sh check >/dev/null; [ $? = 0 ] || fail check
cmp -s $H/config/bundles.properties $apps/hmi/HMI/config/bundles.properties || fail "check changed something"
sh $S/install-hmi-ext.sh >/dev/null; [ $? = 0 ] || fail install
cmp -s $H/jar/TestInterface-H29.319.115.jar $S/TestInterface-H29.319.115.jar || fail "jar not installed"
cmp -s $H/config/bundles.properties $S/bundles.properties || fail "props not installed"
cmp -s $H/jar/oem/TestInterface-H29.319.115.jar $apps/hmi/HMI/jar/TestInterface-H29.319.115.jar || fail "jar backup"
cmp -s $H/config/oem/bundles.properties $apps/hmi/HMI/config/bundles.properties || fail "props backup"
cmp -s $S/backup/bundles.properties $apps/hmi/HMI/config/bundles.properties || fail "card backup"
sh $S/install-hmi-ext.sh >/dev/null; [ $? = 2 ] || fail "second install should be 2"
sh $S/uninstall-hmi-ext.sh >/dev/null; [ $? = 0 ] || fail uninstall
cmp -s $H/config/bundles.properties $apps/hmi/HMI/config/bundles.properties || fail "props restored"
cmp -s $H/jar/TestInterface-H29.319.115.jar $apps/hmi/HMI/jar/TestInterface-H29.319.115.jar || fail "jar restored"
# reinstall over restored OEM with existing backups (update path)
sh $S/install-hmi-ext.sh >/dev/null; [ $? = 0 ] || fail "reinstall"
# foreign bundles.properties -> refuse
sh $S/uninstall-hmi-ext.sh >/dev/null; rm -rf $H/jar/oem $H/config/oem
echo "# x" >> $H/config/bundles.properties
cp $H/config/bundles.properties $t/before
sh $S/install-hmi-ext.sh >/dev/null; [ $? = 1 ] || fail "foreign file must abort"
cmp -s $H/config/bundles.properties $t/before || fail "abort changed file"
echo "installer test: OK"
