#!/usr/bin/env python3
"""Host test for aaappd v3 direct link: builds aaappd for Linux, starts it with a
fake /ramdisk/sdmods and card, then runs every RadioFiles op and key=value
message over TCP and checks the answers.   python3 test/rf_test.py"""
import os, socket, struct, subprocess, sys, tempfile, time
here = os.path.dirname(os.path.abspath(__file__))
t = tempfile.mkdtemp()
ram = t + "/ram/"; card = t + "/card"
os.makedirs(ram + "aaapp"); os.makedirs(card + "/mods/log")
open(ram + "card", "w").write(card + "\n")
open(card + "/mods/log/aa6.log", "wb").write(bytes(range(256)) * 40)   # 10240 bytes
exe = t + "/aaappd"
subprocess.check_call(["gcc", "-O2", "-o", exe, here + "/../aaappd.c"])
env = dict(os.environ, AAAPPD_RAM=ram)
p = subprocess.Popen([exe, "-p", "17313", "-r", "17315", "-b", "0", "-d", ram + "aaapp"], env=env)
fail = 0
def chk(c, what):
    global fail
    if not c: print("FAIL", what); fail = 1
try:
    time.sleep(0.5)
    s = socket.create_connection(("127.0.0.1", 17315), 2); s.settimeout(3)
    def send(tp, d): s.sendall(struct.pack(">H", len(d) + 1) + tp + d)
    def recv():
        h = b""
        while len(h) < 2: h += s.recv(2 - len(h))
        n = struct.unpack(">H", h)[0]; d = b""
        while len(d) < n: d += s.recv(n - len(d))
        return d[:1], d[1:]
    seq = [0]
    def rq(op, *args):
        seq[0] += 1
        send(b"B", bytes([op]) + struct.pack(">H", seq[0]) + b"".join(args))
        tp, d = recv(); chk(tp == b"B" and d[0] == op and struct.unpack(">H", d[1:3])[0] == seq[0], "frame op %d" % op)
        return struct.unpack("b", d[3:4])[0], d[4:]
    send(b"P", b""); tp, d = recv(); chk(tp == b"P" and d.startswith(b"aaappd 3 card=" + card.encode()), "ping %r" % d)
    st, d = rq(1); chk(st == 0 and b"direkt" in d, "info %r" % d)
    # READ in 4000-byte steps
    data = b""; off = 0
    while True:
        st, d = rq(2, struct.pack(">IH", off, 4000), b"mods/log/aa6.log")
        data += d; off += len(d)
        if st == 1: break
        chk(st == 0, "read st %d" % st)
    chk(data == bytes(range(256)) * 40, "read content %d" % len(data))
    st, d = rq(2, struct.pack(">IH", 0, 100), b"mods/../x"); chk(st == -1, "bad path")
    st, d = rq(2, struct.pack(">IH", 0, 100), b"mods/none"); chk(st == -2, "missing file")
    # write: OPENW, 2 WRITEs (no answer), CLOSE
    st, _ = rq(3, b"\0", b"mods/new/dir/f.bin"); chk(st == 0, "openw")
    blob = os.urandom(12000)
    send(b"B", bytes([4]) + b"\0\1" + struct.pack(">I", 0) + blob[:8000])
    send(b"B", bytes([4]) + b"\0\2" + struct.pack(">I", 8000) + blob[8000:])
    st, d = rq(5); chk(st == 0 and struct.unpack(">I", d)[0] == 12000, "close %d %r" % (st, d))
    chk(open(card + "/mods/new/dir/f.bin", "rb").read() == blob, "written content")
    # wrong offset -> error answer for WRITE
    rq(3, b"\0", b"ram/x.txt")
    send(b"B", bytes([4]) + b"\0\7" + struct.pack(">I", 5) + b"abc")
    tp, d = recv(); chk(d[0] == 4 and struct.unpack("b", d[3:4])[0] == -5, "write offset error")
    rq(5)
    st, d = rq(7, b"\0\0", b"mods/new/dir"); chk(st == 0 and d == b"\0f.bin\n", "list %r" % d)
    st, _ = rq(8, b"ram/a/b/c"); chk(st == 0 and os.path.isdir(ram + "a/b/c"), "mkdir")
    st, _ = rq(6, b"mods/new/dir/f.bin"); chk(st == 0 and not os.path.exists(card + "/mods/new/dir/f.bin"), "remove")
    st, _ = rq(9); chk(st == -7, "unknown op")
    # messages
    def msg(m):
        send(b"M", m); tp, d = recv(); chk(tp == b"M", "msg frame"); return d
    chk(msg(b"limit=80 osm") == b"ok" and open(ram + "aaapp/limit.txt").read() == "80 osm\n", "limit")
    chk(msg(b"ram=media/now.txt|a\\nb") == b"ok" and open(ram + "media/now.txt").read() == "a\nb", "ram")
    chk(msg(b"nav=S 1") == b"ok" and open(card + "/mods/log/nav.log").read().endswith(" S 1\n"), "nav")
    chk(msg(b"foo=bar") == b"ok" and open(ram + "aalink/foo.txt").read() == "bar\n", "generic")
    chk(msg(b"Bad=1").startswith(b"err"), "bad key")
    # wlan.txt
    w = open(ram + "aaapp/wlan.txt").read()
    chk(w.startswith("ip=") and "rport=17315" in w and " v=3 " in w, "wlan.txt %r" % w)
    # second client replaces the first
    s2 = socket.create_connection(("127.0.0.1", 17315), 2); s2.settimeout(3)
    s2.sendall(b"\0\1P"); d = s2.recv(100); chk(d[2:3] == b"P", "second client")
    print("wlan.txt:", w.strip())
finally:
    p.kill()
print("FAIL" if fail else "OK aaappd v3 direct link")
sys.exit(fail)
