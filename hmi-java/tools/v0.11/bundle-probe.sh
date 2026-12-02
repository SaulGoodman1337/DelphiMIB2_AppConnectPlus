#!/bin/ksh
# ProjectionKeys 0.11 isolated probe. Separate J9, no HMI restart, no writes, no mount.
# Call: ksh /sdc1/projectionkeys/bundle-probe.sh
echo 'PK_BP_SH 0.11'
case "$0" in
    /*/bundle-probe.sh) DIR=${0%/*} ;;
    *) echo 'PK_BP_SH_FAIL_PATH: use ksh /sdc1/projectionkeys/bundle-probe.sh'; exit 2 ;;
esac
JAVA_HOME=/ifs2
PRJBASE=/extbin/apps
JAVA_HOME2=$PRJBASE/J9
J9LIB=$JAVA_HOME2/lib
J9LIBF=$J9LIB/jclFoundation11
J9=$JAVA_HOME/j9
MIBJAR=$PRJBASE/hmi/HMI/jar
MIBLIB=$PRJBASE/hmi/HMI/lib
export JAVA_HOME JAVA_HOME2
LD_LIBRARY_PATH="$JAVA_HOME:$JAVA_HOME2/bin:$JAVA_HOME2/lib"
LD_BOOTLIBRARY_PATH=$LD_LIBRARY_PATH
export LD_LIBRARY_PATH LD_BOOTLIBRARY_PATH
[ -x "$J9" ] || { echo "PK_BP_SH_FAIL: $J9"; exit 2; }
# OEM boot order, with the TestInterface jar replaced by the SD copy (original classes + ProbeActivator).
BCP=
for f in /ifs1/delphi.jxe /ifs1/MIBHMI.jxe "$DIR/TestInterface-PK-probe.jar" "$J9LIB/charconv.zip" "$J9LIBF/locale.zip" "$MIBJAR/GEM.jar" "$MIBLIB/bcprov-jdk14.jar" "$J9LIBF/ext/j9jce.jar" "$DIR/BundleProbe.jar"; do
    [ -r "$f" ] || { echo "PK_BP_SH_FAIL_READ: $f"; exit 2; }
    case "$BCP" in '') BCP=$f ;; *) BCP=$BCP:$f ;; esac
done
"$J9" -jcl:foun11 -Xmx12m "-Dcom.ibm.oti.vm.bootstrap.library.path=$LD_BOOTLIBRARY_PATH" "-Djava.library.path=$LD_LIBRARY_PATH" "-Xbootclasspath:$BCP" projectionkeys.bundle.BundleProbe de.vw.mib.debuginterface.target.keypanel.KeyPanelTarget 2>&1
echo "PK_BP_SH_JVM_RC=$?"
