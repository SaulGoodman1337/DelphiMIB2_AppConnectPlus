#!/bin/ksh
# This does NOT load or restart HMI. Writes only the mode file on the same SD.
case "$0" in
    /sdc1/projectionkeys/mode.sh|/sdc2/projectionkeys/mode.sh) DIR=${0%/*} ;;
    *) echo 'PK_MODE_FAIL_PATH'; exit 2 ;;
esac
if [ "$#" -ne 1 ]; then echo 'Usage: ksh /sdc1/projectionkeys/mode.sh off|active|status'; exit 2; fi
case "$1" in
    off)
        if ! printf 'OFF\n' > "$DIR/mode.txt"; then echo 'PK_MODE_WRITE_FAILED'; exit 3; fi
        echo 'PK_MODE_OFF: SD marker written; original functions requested'; exit 0 ;;
    active|status) ;;
    *) echo 'PK_MODE_FAIL_ARGS'; exit 2 ;;
esac
if [ ! -r "$DIR/ProjectionKeysActive_EXPERIMENTAL.jar" ]; then echo 'PK_MODE_MISSING_JAR'; exit 3; fi
P=$(command -v pidin 2>/dev/null)
if [ -z "$P" ]; then echo 'PK_MODE_PIDIN_MISSING: cannot verify loaded HMI'; exit 3; fi
ARGS=$("$P" ar 2>&1)
RC=$?
if [ "$RC" -ne 0 ]; then echo 'PK_MODE_PIDIN_FAILED'; echo "$ARGS"; exit 3; fi
COUNT=0
MATCH=0
while IFS= read -r line; do
    case "$line" in
        *de.vw.mib.MIBMain*)
            COUNT=$((COUNT+1))
            case "$line" in *"-Xbootclasspath/p:$DIR/ProjectionKeysActive_EXPERIMENTAL.jar"*)
                case "$line" in *"-Dprojectionkeys.modefile=$DIR/mode.txt"*) MATCH=$((MATCH+1));; esac ;;
            esac ;;
    esac
done <<EOF_ARGS
$ARGS
EOF_ARGS
if [ "$COUNT:$MATCH" != 1:1 ]; then
    echo 'PK_MODE_OVERLAY_NOT_VERIFIED: no mode change; no HMI restart'
    exit 4
fi
if [ "$1" = status ]; then
    echo 'PK_MODE_COMMAND_LINE_MATCH: class loading still needs proof'
    if [ -r "$DIR/mode.txt" ]; then IFS= read -r MODE < "$DIR/mode.txt"; echo "PK_MODE_MARKER=$MODE"; fi
    exit 0
fi
# Intentionally require explicit independent bench confirmation. A matching
# command line does not prove that the correct classes have loaded.
if [ "${PK_BENCH_CONFIRMED:-}" != YES ]; then
    echo 'PK_MODE_REFUSED: only after controlled bench launch and class-load proof'
    exit 5
fi
if ! printf 'ACTIVE\n' > "$DIR/mode.txt"; then echo PK_MODE_WRITE_FAILED; exit 3; fi
echo 'PK_MODE_ACTIVE_MARKER_WRITTEN: runtime guards may still refuse routing'
exit 0
