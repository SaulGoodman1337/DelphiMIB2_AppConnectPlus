#!/usr/bin/env python3
"""mcpfast: patcht die MCP-Decoderfirmware (mcp.bin, Cortex-M4 IPU2) des MIB2 Delphi.

Befund (RE-Repo docs/android-auto/decoder-latenz-iva-hd.md): Nach jeder EDMA-Kopie einer Bildebene
(Luma Event 0x10, Chroma Event 0x11) wartet die OEM-Firmware fest Task_sleep(2) (0x85e2ddf4), statt
das Fertig-Bit (EDMA3 IPR, OPT TCINTEN=1) abzufragen. Der Patch ersetzt die unbenutzte OEM-Warteschleife
0x85e1d03c durch eine eigene Abfrage (v3: Kanal-Interrupt per IECR 0x85e22216 aus, IPR lesen 0x85e221dc, bei
gesetztem Bit per ICR 0x85e22232 loeschen, sonst in Runden mit Task_sleep(1), hoechstens ca. 26 ms) und ruft sie an den vier Decoder-Stellen (H.264 und
MPEG-4) statt Task_sleep(2) auf. Danach wird die CRC32 von Record 2 im Container-Kopf neu gesetzt.

Aufruf: patch_mcp.py <oem mcp.bin> <ausgabe mcp.bin>
Jede Stelle wird vorher gegen die OEM-Bytes geprueft; Eingabe muss SHA256 488588f4... haben.
"""
import hashlib
import struct
import sys
import zlib

OEM_SHA256 = "488588f4a7b6ff3570c5803aab0bccfffe3db2239bafe9f38dcb5226acb43ab5"

# Poll-Funktion v3 an 0x85e1d03c (Thumb-2, Quelle features/mcpfast/poll_v3.s, llvm-mc + ld.lld, 46 Byte):
#   push {r4,r5,r6,lr}; mov r5,r0
#   bl 0x85e22216                            ; IECR(ev): Abschluss-Interrupt dieses Kanals aus (neu in v3)
#   movs r6,#8
# 1: mov.w r4,#0x2000                         ; ca. 2 ms Abfrage
# 2: mov r0,r5; bl 0x85e221dc; cbnz r0,3f; subs r4,#1; bne 2b
#    movs r0,#1; bl 0x85e2ddf4                ; Task_sleep(1): CPU abgeben
#    subs r6,#1; bne 1b; pop {r4,r5,r6,pc}    ; nach 8 Runden aufgeben (max. ca. 26 ms)
# 3: mov r0,r5; bl 0x85e22232; pop {r4,r5,r6,pc}
# Warum IECR (RE-Repo decoder-latenz-iva-hd.md Abschnitt 12): Die Kanal-Einrichtung 0x85e1cf94 schaltet per IESR
# den Abschluss-Interrupt der Kanaele 0x10/0x11 ein. Die OEM-ISR 0x85e2c7a0 (Hwi) liest IPR, ruft die Stub-Callbacks
# 0x85e0f151/0x85e0f171 ("Decoder dmaLuma/ChromaCompleteIsr not implemented") und LOESCHT das Bit per ICR. Gewinnt die
# ISR das Rennen, sieht die Abfrage das Fertig-Bit nie und laeuft in den Timeout: v1 genau 75 ms je Ebene (146 ms
# beide), v2 waeren es 26 ms. Mit IECR bleibt das Bit stehen, bis die Abfrage es selbst quittiert.
# v2 (nicht gebaut) = v3 ohne IECR; v1 (SD-67 bis SD-73) pollte 0x40000 Mal am Stueck.
POLL_VA = 0x85E1D03C
POLL_OLD = bytes.fromhex("30b505460024adf1140d15e0b4f57a7f18bf641c10d102a810f0dcf92ca0009002ac019594e803000022022301f0")
POLL_NEW = bytes.fromhex("70b5054605f0e9f808264ff40054284605f0c6f838b9013cf9d1012010f0ccfe013ef2d170bd284605f0e5f870bd")

# (VA, OEM-Bytes "movs r0,#2; bl Task_sleep", neu "movs r0,#ev; bl 0x85e1d03c", Beschreibung)
SITES = [
    (0x85E10280, "02201df0b7fd", "10200cf0dbfe", "H.264 Luma (Event 0x10)"),
    (0x85E102A4, "02201df0a5fd", "11200cf0c9fe", "H.264 Chroma (Event 0x11)"),
    (0x85E18128, "022015f063fe", "102004f087ff", "MPEG-4 Luma (Event 0x10)"),
    (0x85E18144, "022015f055fe", "112004f079ff", "MPEG-4 Chroma (Event 0x11)"),
]

HDR_COUNT = 0x50
HDR_RECS = 0x54
REC_SIZE = 20
CODE_REC = 2


def main():
    if len(sys.argv) != 3:
        sys.exit(__doc__)
    data = bytearray(open(sys.argv[1], "rb").read())
    sha = hashlib.sha256(data).hexdigest()
    if sha != OEM_SHA256:
        sys.exit("Eingabe ist nicht die OEM-mcp.bin (sha256 %s)" % sha)
    count = struct.unpack_from("<I", data, HDR_COUNT)[0]
    if count != 7:
        sys.exit("unerwartete Record-Anzahl %d" % count)
    recs = [list(struct.unpack_from("<5I", data, HDR_RECS + i * REC_SIZE)) for i in range(count)]
    for i, (off, addr, fsz, msz, crc) in enumerate(recs):
        if fsz and zlib.crc32(bytes(data[off:off + fsz])) != crc:
            sys.exit("OEM-CRC von Record %d stimmt nicht" % i)
    off, addr, fsz, msz, crc = recs[CODE_REC]

    def fo(va):
        o = va - addr + off
        if not (off <= o < off + fsz):
            sys.exit("VA 0x%x liegt nicht in Record 2" % va)
        return o

    def put(va, old, new, what):
        o = fo(va)
        if bytes(data[o:o + len(old)]) != old:
            sys.exit("%s: OEM-Bytes an 0x%x weichen ab" % (what, va))
        if len(old) != len(new):
            sys.exit("%s: Laenge" % what)
        data[o:o + len(new)] = new
        print("  0x%08x  %-28s %s -> %s" % (va, what, old.hex(), new.hex()))

    print("mcpfast-Patch:")
    put(POLL_VA, POLL_OLD, POLL_NEW, "Poll-Funktion (ex DMA-Wait)")
    for va, old, new, what in SITES:
        put(va, bytes.fromhex(old), bytes.fromhex(new), what)

    newcrc = zlib.crc32(bytes(data[off:off + fsz]))
    struct.pack_into("<I", data, HDR_RECS + CODE_REC * REC_SIZE + 16, newcrc)
    print("  Record 2 CRC32 %08x -> %08x" % (crc, newcrc))
    open(sys.argv[2], "wb").write(data)
    print("  Ausgabe %s, %d Bytes, sha256 %s" % (sys.argv[2], len(data), hashlib.sha256(data).hexdigest()))


if __name__ == "__main__":
    main()
