#!/bin/ksh
# One isolated J9; no MIBMain, services, networking, mount changes or flash writes.
case "$0" in /sdc1/sdruntime/run.sh|/sdc2/sdruntime/run.sh) DIR=${0%/*};; *) exit 2;; esac
[ "$#:$1" = '1:demo' ] || exit 2
[ -f "$DIR/RUN_ONCE.txt" ] || { echo SDRT_NOT_ARMED; exit 0; }
IFS= read -r ARM < "$DIR/RUN_ONCE.txt" || exit 3
[ "$ARM" = 'DEMO_AFTER_BACKUP' ] || exit 3
# Consume authorization before launch; no retries on next boot.
MV=$(command -v mv 2>/dev/null) || exit 3
[ ! -e "$DIR/CONSUMED.txt" ] || exit 3
"$MV" "$DIR/RUN_ONCE.txt" "$DIR/CONSUMED.txt" || exit 3
[ ! -e "$DIR/RUN_ONCE.txt" ] || exit 3
[ -r "$DIR/Runtime.jar" ] && [ -r "$DIR/VehicleMonitor.jar" ] || exit 4
J9=/ifs2/j9
[ -x "$J9" ] || exit 4
JAVA_HOME=/ifs2
JAVA_HOME2=/extbin/apps/J9
LD_LIBRARY_PATH="$JAVA_HOME:$JAVA_HOME2/bin:$JAVA_HOME2/lib"
LD_BOOTLIBRARY_PATH=$LD_LIBRARY_PATH
export JAVA_HOME JAVA_HOME2 LD_LIBRARY_PATH LD_BOOTLIBRARY_PATH
# Use J9's own foundation classes, not the OEM HMI bootclasspath.
"$J9" -jcl:foun11 -Xmx12m "-Dcom.ibm.oti.vm.bootstrap.library.path=$LD_BOOTLIBRARY_PATH" "-Djava.library.path=$LD_LIBRARY_PATH" -cp "$DIR/Runtime.jar:$DIR/VehicleMonitor.jar" sdruntime.Runtime demo
RC=$?
echo "SDRT_J9_RC=$RC"
exit "$RC"
