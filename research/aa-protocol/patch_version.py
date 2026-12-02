#!/usr/bin/env python3
"""Erzeugt eine libautoreceiver.so.1, die beim Telefon GAL-Protokoll <major>.<minor> anfragt.

Nur fuer den isolierten Pruefstand. Aendert genau zwei ARM-Immediates in
Controller::sendVersionRequest (OEM-Build gal_v1_3, 2016-06-28):
  0x75004  mov r2,#3   (03 20 a0 e3)  -> Minor-Byte der VersionRequest
  0x7503c  mov r3,#3   (03 30 a0 e3)  -> Minor im Logtext "(1,3)"
VA == Dateioffset (erstes LOAD-Segment ab Offset 0, VA 0).
Major 1 bleibt unveraendert. Fuer Major > 1 (z. B. 6.1, Stand Telefone 2026: Anfrage
>= 1.8 -> Telefon antwortet mit seinem Maximum 6.x) werden zusaetzlich drei Befehle
in derselben Funktion umgestellt (Major teilt sich sonst das Register mit Typ 0x0001):
  0x74ff0  mov r3,r0         -> mov r3,#<major>   (e3a030MM)
  0x74ff4  strb r2,[r3,#2]!  -> strb r3,[r0,#3]   (e5c03003)
  0x74ff8  strb r1,[r3,#1]   -> strb r2,[r0,#2]   (e5c02002, r2 = 0)
  0x75058  mov r3,#1         -> mov r3,#<major>   (Log)
0x74ffc (mov r3,r0) setzt r3 danach wie im Original. Layout bleibt gleich.

Zusaetzlich (Standard, abschaltbar mit --keep-unexpected): unbekannte Nachrichten
weiter loggen ("Sending unexpected message on channel %d"), aber nichts senden.
In MessageRouter::sendUnexpectedMessage direkt nach dem Logaufruf zurueckkehren:
  0x7f7b4  add r3,sp,#16 (10 30 8d e2) -> add sp,sp,#0x14 (14 d0 8d e2)
  0x7f7b8  mov r2,#0     (00 20 a0 e3) -> pop {r4,r5,pc}  (30 80 bd e8)
Grund: MessageRouter::sendUnexpectedMessage (0x7f780) uebergibt an
ChannelManager::queueOutgoing ein uninitialisiertes r2 (bool, setzt das
Control-Flag des Frames zufaellig). Dieser OEM-Pfad wurde mit 1.3-Telefonen nie
benutzt; mit 1.7 loest er aus, und am Geraet folgte jeweils ein SIGSEGV (memset).
Alles andere bleibt byte-identisch.

Aufruf: patch_version.py <OEM libautoreceiver.so.1> <minor 4..15 | major.minor> <Ausgabedatei> [--keep-unexpected]
  z. B. 7 (= 1.7) oder 6.1
"""
import hashlib
import sys

OEM_SHA256 = "e14aa58d7867955d968d291fd43b941223fb5072ca7184d8885ef40f2323c92d"
OEM_SIZE = 1621327
SITES = (
    (0x75004, bytes.fromhex("0320a0e3")),  # mov r2, #3 -> Nachricht Byte 5 (Minor low)
    (0x7503c, bytes.fromhex("0330a0e3")),  # mov r3, #3 -> Log
)


MAJOR_SITE = (0x74ff0, bytes.fromhex("0030a0e10220e3e50110c3e5"))  # mov r3,r0; strb r2,[r3,#2]!; strb r1,[r3,#1]
MAJOR_LOG = (0x75058, bytes.fromhex("0130a0e3"))  # mov r3,#1


def major_code(major: int) -> bytes:
    return bytes([major, 0x30, 0xa0, 0xe3]) + bytes.fromhex("0330c0e5" "0220c0e5")


DROP_SITE = (0x7f7b4, bytes.fromhex("10308de20020a0e3"), bytes.fromhex("14d08de23080bde8"))


def patch(data: bytes, minor: int, drop_unknown: bool = True, major: int = 1) -> bytes:
    if major == 1 and not 4 <= minor <= 15:
        raise ValueError("minor muss 4..15 sein (bei Major 1)")
    if not 1 <= major <= 15 or not 0 <= minor <= 15:
        raise ValueError("major 1..15, minor 0..15")
    if len(data) != OEM_SIZE or hashlib.sha256(data).hexdigest() != OEM_SHA256:
        raise ValueError("Eingabe ist nicht die OEM-libautoreceiver.so.1 (SHA-256/Groesse)")
    out = bytearray(data)
    for off, orig in SITES:
        if out[off:off + 4] != orig:
            raise ValueError(f"unerwartete Bytes bei 0x{off:x}")
        out[off] = minor  # imm8 im niedrigsten Byte, Rotation 0
    if major != 1:
        for (off, orig), new in ((MAJOR_SITE, major_code(major)), (MAJOR_LOG, bytes([major, 0x30, 0xa0, 0xe3]))):
            if out[off:off + len(orig)] != orig:
                raise ValueError(f"unerwartete Bytes bei 0x{off:x}")
            out[off:off + len(new)] = new
    if drop_unknown:
        off, orig, new = DROP_SITE
        if out[off:off + len(orig)] != orig:
            raise ValueError(f"unerwartete Bytes bei 0x{off:x}")
        out[off:off + len(new)] = new
    return bytes(out)


def main(argv):
    keep = "--keep-unexpected" in argv
    argv = [a for a in argv if a != "--keep-unexpected"]
    if len(argv) != 4:
        print(__doc__)
        return 2
    src, ver, dst = argv[1], argv[2], argv[3]
    major, minor = (int(x) for x in ver.split(".")) if "." in ver else (1, int(ver))
    data = open(src, "rb").read()
    out = patch(data, minor, drop_unknown=not keep, major=major)
    with open(dst, "wb") as f:
        f.write(out)
    print(f"{dst}: {major}.{minor}, {len(out)} Bytes, SHA-256 {hashlib.sha256(out).hexdigest()}")
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv))
