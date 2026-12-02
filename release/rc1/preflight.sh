#!/bin/ksh
# Read-only checks; no device writes, process changes or mount changes.
echo DELPHI_60FPS_PREFLIGHT_BEGIN
uname -a
for p in /extbin/apps/bin/AndroidAuto /extbin/apps/bin/CarPlay; do
  echo "--- $p ---"
  if [ -f "$p" ]; then
    ls -ld "$p"
    wc -c < "$p"
    if command -v sha256sum >/dev/null 2>&1; then sha256sum "$p"; else echo SHA256_UNAVAILABLE; fi
  else echo MISSING; fi
done
for cmd in pidin mount df sha256sum cmp cksum; do
  command -v "$cmd" 2>/dev/null || echo "MISSING_TOOL $cmd"
done
if command -v mount >/dev/null 2>&1; then mount; fi
if command -v pidin >/dev/null 2>&1; then pidin ar | grep -E 'AndroidAuto|CarPlay|AppConnect|procman'; fi
echo DELPHI_60FPS_PREFLIGHT_END
