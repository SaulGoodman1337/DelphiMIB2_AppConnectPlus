#!/bin/ksh
# ProjectionKeys 0.9. Consolidated isolated tests; no flash writes or HMI restart.
# Call with ksh /sdc1/projectionkeys/run-all.sh (or /sdc2/...).
case "$0" in
    /*/run-all.sh) DIR=${0%/*} ;;
    *) echo 'PK_ALL_FAIL_PATH: use absolute SD path'; exit 2 ;;
esac
if [ "$#" -ne 0 ]; then echo 'PK_ALL_FAIL_ARGS'; exit 2; fi
KSH=$(command -v ksh 2>/dev/null)
if [ -z "$KSH" ]; then echo 'PK_ALL_FAIL_KSH'; exit 2; fi
for f in test.sh classes.sh router.sh HmiClassProbe.jar HmiPassiveOverlay.jar RouterCore.jar RouterSelfTest.jar active-check.sh ProjectionKeysActive_EXPERIMENTAL.jar ActiveSelfTest.jar; do
    if [ ! -r "$DIR/$f" ]; then echo "PK_ALL_FAIL_MISSING: $DIR/$f"; exit 2; fi
done
# Capture output in variables, no tee/cat/dirname/sleep. Print each section.
# One JVM at a time; stop later JVM tests if real-class probe fails.
echo 'PK_ALL 0.9: runtime checks, routing and experimental active overlay self-test'
echo 'PK_ALL_STAGE_STATUS'
"$KSH" "$DIR/test.sh" status
STATUS_RC=$?
echo "PK_ALL_STATUS_RC=$STATUS_RC"
echo 'PK_ALL_STAGE_CLASSES'
"$KSH" "$DIR/classes.sh"
CLASS_RC=$?
echo "PK_ALL_CLASSES_RC=$CLASS_RC"
if [ "$CLASS_RC" -eq 0 ]; then
    echo 'PK_ALL_STAGE_ROUTER'
    "$KSH" "$DIR/router.sh"
    ROUTER_RC=$?
else
    echo 'PK_ALL_ROUTER_SKIPPED_AFTER_CLASS_FAILURE'
    ROUTER_RC=99
fi
echo "PK_ALL_ROUTER_RC=$ROUTER_RC"
if [ "$CLASS_RC" -eq 0 ] && [ "$ROUTER_RC" -eq 0 ]; then
    echo 'PK_ALL_STAGE_ACTIVE_OVERLAY'
    "$KSH" "$DIR/active-check.sh"
    ACTIVE_RC=$?
else
    echo 'PK_ALL_ACTIVE_SKIPPED_AFTER_FAILURE'
    ACTIVE_RC=99
fi
echo "PK_ALL_ACTIVE_RC=$ACTIVE_RC"
echo 'PK_ALL_DONE: isolated tests only, OEM HMI unchanged'
if [ "$STATUS_RC" -ne 0 ] || [ "$CLASS_RC" -ne 0 ] || [ "$ROUTER_RC" -ne 0 ] || [ "$ACTIVE_RC" -ne 0 ]; then exit 1; fi
exit 0
