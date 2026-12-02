#!/bin/ksh
# ProjectionKeys 0.8 runtime - standalone diagnostic, not an installer.
# Invoke with ksh, not sh, and do not source this script.
# All shell operations use builtins; no dirname, pwd, cat, grep, etc.

echo 'PK_PROBE 0.8 router: standalone mock DSI test'
case "$0" in
    /*/router.sh) DIR=${0%/*} ;;
    *) echo 'PK_PROBE_FAIL_PATH: use ksh /sdc1/projectionkeys/router.sh (or /sdc2/...)'; exit 2 ;;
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
# Same boot entries and ordering as the H29.319.115 OEM runHMI.sh.
BCP=
for f in /ifs1/delphi.jxe /ifs1/MIBHMI.jxe "$MIBJAR/TestInterface-H29.319.115.jar" "$J9LIB/charconv.zip" "$J9LIBF/locale.zip" "$MIBJAR/GEM.jar" "$MIBLIB/bcprov-jdk14.jar" "$J9LIBF/ext/j9jce.jar"; do
    if [ ! -r "$f" ]; then
        echo "PK_PROBE_FAIL_PREFLIGHT: cannot read $f"; exit 2
    fi
    case "$BCP" in '') BCP=$f ;; *) BCP=$BCP:$f ;; esac
done
for f in "$DIR/RouterSelfTest.jar" "$DIR/RouterCore.jar" "$PRJBASE/jar/dsiifc.jar"; do
    if [ ! -r "$f" ]; then
        echo "PK_PROBE_FAIL_PREFLIGHT: cannot read $f"; exit 2
    fi
done
echo 'PK_ROUTER_PREFLIGHT_OK'
OUT=$("$J9" -jcl:foun11 -Xmx12m "-Dcom.ibm.oti.vm.bootstrap.library.path=$LD_BOOTLIBRARY_PATH" "-Djava.library.path=$LD_LIBRARY_PATH" "-Xbootclasspath:$BCP" -cp "$DIR/RouterSelfTest.jar:$DIR/RouterCore.jar:$PRJBASE/jar/dsiifc.jar" PkRouterSelfTest 2>&1)
rc=$?
echo "$OUT"
if [ "$rc" -ne 0 ]; then echo "PK_ROUTER_FAIL: JVM exit=$rc"; exit "$rc"; fi
FOUND=0
while IFS= read -r line; do
    [ "$line" = PK_ROUTER_PASS_DRY_RUN ] && FOUND=1
done <<EOF_ROUTER
$OUT
EOF_ROUTER
if [ "$FOUND" -ne 1 ]; then echo 'PK_ROUTER_FAIL_MISSING_MARKER'; exit 4; fi
exit 0
