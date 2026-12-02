#!/bin/ksh
# ProjectionKeys 0.8: read-only discovery. Do not source.
case "$#:$1" in
    1:status) ;;
    *) echo 'Usage: ksh /sdc1/projectionkeys/test.sh status'; exit 2 ;;
esac
echo 'PK_RUNTIME 0.8: read-only status'
# No write, no new JVM, no socket connection, no HMI restart.
NET=/extbin/apps/usr/bin/netstat
if [ ! -x "$NET" ]; then
    NET=$(command -v netstat 2>/dev/null)
fi
if [ -z "$NET" ]; then
    echo 'PK_NETSTAT_UNAVAILABLE'; exit 3
fi
OUT=$("$NET" -an 2>&1)
RC=$?
if [ "$RC" -ne 0 ]; then
    echo "PK_NETSTAT_FAILED=$RC"
    echo "$OUT"
    exit 3
fi
HIT=0
TCP=0
# QNX/BSD netstat: Proto Recv-Q Send-Q Local Address Foreign Address (state).
# Only report local TCP listeners, not peer ports or established connections.
while read -r proto recv send localaddr foreignaddr state tail; do
    case "$proto" in
        tcp|tcp4|tcp6) TCP=1 ;;
        *) continue ;;
    esac
    case "$state" in LISTEN|LISTENING) ;; *) continue ;; esac
    case "$localaddr" in
        *.4477|*:4477|*.4478|*:4478|*.12345|*:12345)
            echo "PK_CANDIDATE_LISTENER $proto $localaddr $state"
            HIT=1 ;;
    esac
done <<EOF_NETSTAT
$OUT
EOF_NETSTAT
if [ "$TCP" -eq 0 ]; then
    echo 'PK_TCP_FORMAT_UNKNOWN_OR_EMPTY: raw netstat follows'
    echo "$OUT"
    exit 3
fi
if [ "$HIT" -eq 0 ]; then
    echo 'PK_NO_KNOWN_DEBUG_LISTENER'
else
    echo 'PK_LISTENER_FOUND: identity not confirmed'
fi
echo 'PK_RUNTIME_DONE: no commands sent to HMI'
exit 0
