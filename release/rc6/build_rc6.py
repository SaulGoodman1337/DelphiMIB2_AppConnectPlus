#!/usr/bin/env python3
"""Offline RC5 + four frame credits; no autostart or device installation."""
import argparse
import hashlib
from pathlib import Path

RC5_SHA256 = "e2907d04218c9b8f4731b5138519913b0c7419ac3045919dbb8808d2014ef51b"
SIZE = 482967
CREDIT = 0x24d94
CHECKS = {
    CREDIT: bytes.fromhex("01 10 a0 e3"),
    0x24df8: bytes.fromhex("6e 30 a0 e3"),
    0x25008: bytes.fromhex("3c 20 a0 e3"),
}


def digest(data):
    return hashlib.sha256(data).hexdigest()


def combine(source):
    if len(source) != SIZE or digest(source) != RC5_SHA256:
        raise ValueError("Input is not the documented RC5 binary")
    for offset, expected in CHECKS.items():
        if source[offset:offset + 4] != expected:
            raise ValueError(f"Unexpected instruction at {offset:#x}")
    output = bytearray(source)
    output[CREDIT] = 4
    output = bytes(output)
    if output[:CREDIT] != source[:CREDIT] or output[CREDIT + 1:] != source[CREDIT + 1:]:
        raise ValueError("Unexpected differences")
    if output[CREDIT:CREDIT + 4] != bytes.fromhex("04 10 a0 e3"):
        raise ValueError("Unexpected credit instruction")
    return output


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("rc5", type=Path, help="exact documented RC5 binary")
    parser.add_argument("output", type=Path, help="new output file; never overwritten")
    args = parser.parse_args()
    try:
        output = combine(args.rc5.read_bytes())
        with args.output.open("xb") as stream:
            stream.write(output)
    except (OSError, ValueError) as exc:
        parser.exit(1, f"STOP: {exc}\n")
    print(f"SHA256 {digest(output)}  {args.output}")
    print("Offline candidate only; autostart not implemented; P0 HOLD.")


if __name__ == "__main__":
    main()
