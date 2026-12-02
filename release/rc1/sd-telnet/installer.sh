#!/bin/ksh
# P0 HOLD: all write operations disabled. No device file modifications.
case "${1-}" in
  install|rollback)
    echo 'P0_HOLD: AP Protection / EMB risk unresolved. No changes made.' >&2
    exit 1
    ;;
  check)
    case "${2-}" in
      aa) name=AndroidAuto;;
      cp) name=CarPlay;;
      *) echo 'Usage: ksh installer.sh check aa|cp' >&2; exit 2;;
    esac
    [ "$#" -eq 2 ] || exit 2
    p=/extbin/apps/bin/$name
    [ -f "$p" ] && [ ! -L "$p" ] || { echo 'Missing/nonregular OEM file'; exit 1; }
    ls -ld "$p"
    if command -v sha256sum >/dev/null 2>&1; then
      sha256sum "$p"
    elif command -v cksum >/dev/null 2>&1; then
      cksum "$p"
    else
      echo 'No checksum utility available'
    fi
    echo 'P0_HOLD: inventory only; no installation approval.'
    ;;
  *) echo 'Usage: ksh installer.sh check aa|cp (all writes blocked)' >&2; exit 2;;
esac
