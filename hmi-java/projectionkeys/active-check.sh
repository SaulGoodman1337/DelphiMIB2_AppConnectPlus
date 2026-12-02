#!/bin/ksh
# ProjectionKeys 0.9 active overlay class test - standalone diagnostic, not an installer.
# Invoke with ksh, not sh, and do not source this script.
# All shell operations use builtins; no dirname, pwd, cat, grep, etc.

echo 'PK_PROBE 0.9 active overlay class test: standalone J9 diagnostic'
case "$0" in
    /*/active-check.sh) DIR=${0%/*} ;;
    *) echo 'PK_PROBE_FAIL_PATH: use ksh /sdc1/projectionkeys/active-check.sh (or /sdc2/...)'; exit 2 ;;
esac
case "$DIR" in
    *:*|*' '*) echo 'PK_PROBE_FAIL_PATH: spaces/colons not supported'; exit 2 ;;
esac
echo "PK_PROBE_DIR=$DIR"

JAVA_HOME=/ifs2
PRJBASE=/extbin/apps
JAVA_HOME2=$PRJBASE/J9
J9LIB=$JAVA_HOME2/lib
J9LIBF=$J9LIB/jclFoundation11
J9=$JAVA_HOME/j9
if [ -d "$PRJBASE/hmi" ]; then
    VWHMIBASE_DIR=$PRJBASE/hmi/HMI
elif [ -d "$PRJBASE/HMI" ]; then
    VWHMIBASE_DIR=$PRJBASE/HMI/hmi
else
    echo 'PK_PROBE_FAIL_PREFLIGHT: OEM HMI directory missing'; exit 2
fi
MIBJAR=$VWHMIBASE_DIR/jar
MIBLIB=$VWHMIBASE_DIR/lib
export JAVA_HOME JAVA_HOME2
# Use the known OEM library locations, not the current directory or SD card.
LD_LIBRARY_PATH="$JAVA_HOME:$JAVA_HOME2/bin:$JAVA_HOME2/lib"
LD_BOOTLIBRARY_PATH=$LD_LIBRARY_PATH
export LD_LIBRARY_PATH LD_BOOTLIBRARY_PATH

if [ ! -x "$J9" ]; then
    echo "PK_PROBE_FAIL_PREFLIGHT: not executable: $J9"; exit 2
fi
# Original boot entries, followed by DSI interface JAR for this isolated probe.
BCP=
for f in /ifs1/delphi.jxe /ifs1/MIBHMI.jxe "$MIBJAR/TestInterface-H29.319.115.jar" "$J9LIB/charconv.zip" "$J9LIBF/locale.zip" "$MIBJAR/GEM.jar" "$MIBLIB/bcprov-jdk14.jar" "$J9LIBF/ext/j9jce.jar" "$PRJBASE/jar/dsiifc.jar"; do
    if [ ! -r "$f" ]; then
        echo "PK_PROBE_FAIL_PREFLIGHT: cannot read $f"; exit 2
    fi
    case "$BCP" in '') BCP=$f ;; *) BCP=$BCP:$f ;; esac
done
for f in "$DIR/ProjectionKeysActive_EXPERIMENTAL.jar" "$DIR/ActiveSelfTest.jar" "$DIR/RouterSelfTest.jar"; do
    if [ ! -r "$f" ]; then echo "PK_ACTIVE_FAIL_PREFLIGHT: cannot read $f"; exit 2; fi
done
echo 'PK_ACTIVE_PREFLIGHT_OK'
# No OEM main class, no modefile property, no vehicle services. The active
# overlay is loaded in a separate JVM and tested against mock endpoints.
OUT=$("$J9" -jcl:foun11 -Xmx12m "-Dcom.ibm.oti.vm.bootstrap.library.path=$LD_BOOTLIBRARY_PATH" "-Djava.library.path=$LD_LIBRARY_PATH" "-Xbootclasspath:$BCP" "-Xbootclasspath/p:$DIR/ProjectionKeysActive_EXPERIMENTAL.jar" -cp "$DIR/ActiveSelfTest.jar:$DIR/RouterSelfTest.jar" ActiveClassProbe 2>&1)
RC=$?
echo "$OUT"
if [ "$RC" -ne 0 ]; then echo "PK_ACTIVE_FAIL_JVM=$RC"; exit "$RC"; fi
CLASSES=0
TEST=0
while IFS= read -r line; do
    case "$line" in
        PK_ACTIVE_PASS_CLASSES) CLASSES=1 ;;
        PK_ACTIVE_PASS_ISOLATED) TEST=1 ;;
    esac
done <<EOF_ACTIVE
$OUT
EOF_ACTIVE
if [ "$CLASSES:$TEST" != 1:1 ]; then echo PK_ACTIVE_FAIL_MARKERS; exit 4; fi
echo 'PK_ACTIVE_CHECK_DONE: active bytecode loaded only in separate JVM'
exit 0
