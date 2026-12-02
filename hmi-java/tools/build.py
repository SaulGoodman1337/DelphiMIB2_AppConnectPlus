"""Reproducible ProjectionKeys build from the owner's firmware dump. Host-side only, no device I/O.

  python3 tools/build.py --jxe2jar <checkout of github.com/luka-dev/jxe2jar> [--work DIR] [--out dist]

Inputs: firmware/EXTBIN_APPS.bin (LFS), JDK 17+, python-lzo, ASM 9.7 (+tree/analysis; fetched from Maven Central
if missing, SHA-256 pinned). Steps: extract EXTBIN_APPS (tar.gz) -> vwjxe.ifs (QNX IFS, LZO) -> MIBHMI.jxe ->
jxe2jar -> compile against J9 Foundation 1.1 + firmware classes -> classfile 46 -> weave the nine OEM classes
(SHA-256 fingerprint guarded) -> static link check -> bytecode verification -> host self-tests -> SD folder.
"""
import argparse, hashlib, io, os, shutil, struct, subprocess, sys, tarfile, urllib.request, zipfile
from pathlib import Path

REPO = Path(__file__).resolve().parent.parent
SRC = REPO / "source"
EXTBIN_SHA = "4241058e0d69dfdfaf1b0d7569b5cd42cf8db9c57037d3d6da6e3fbf91d6346c"
JXE = {"MIBHMI": (0x10000, 0x2840e79, "8a5bd5fbd4dfcf1327c092212f9c9c549a8c925bfa6855117365120f7a7cf152")}
ASM = {"asm": "adf46d5e34940bdf148ecdd26a9ee8eea94496a72034ff7141066b3eea5c4e9d", "asm-tree": None, "asm-analysis": None}
FILES = ["extbin/apps.tmp/bin/vwjxe.ifs", "extbin/apps.tmp/jar/dsiifc.jar",
         "extbin/apps.tmp/J9/lib/jclFoundation11/classes.zip", "extbin/apps.tmp/hmi/HMI/runHMI.sh"]
SD_SCRIPTS = ["active-check.sh", "classes.sh", "mode.sh", "router.sh", "run-all.sh", "test.sh"]

def sha(p): return hashlib.sha256(Path(p).read_bytes()).hexdigest()
def zadd(z, f, name):
    """Deterministic entry (fixed timestamp), so the same sources give the same JAR SHA-256."""
    i = zipfile.ZipInfo(name, (1980, 1, 1, 0, 0, 0)); i.compress_type = zipfile.ZIP_DEFLATED; z.writestr(i, Path(f).read_bytes())
def run(*a, **k):
    print("+", " ".join(str(x) for x in a)[:200]); subprocess.run([str(x) for x in a], check=True, **k)

def extract(work):
    fw = REPO / "firmware" / "EXTBIN_APPS.bin"
    if sha(fw) != EXTBIN_SHA: raise SystemExit("EXTBIN_APPS.bin is not the expected H29.319.115 dump (LFS pointer?)")
    out = work / "fw"
    if all((out / f).exists() for f in FILES): return out
    with tarfile.open(fw) as t:
        for f in FILES: t.extract(f, out, filter="data")
    return out

def decompress_ifs(ifs):
    import lzo
    d = Path(ifs).read_bytes()
    if struct.unpack_from("<I", d, 0)[0] != 0x00FF7EEB or d[6] & 0x1C != 0x08: raise SystemExit("unexpected IFS header")
    start = struct.unpack_from("<I", d, 0x20)[0]  # startup_size
    out = bytearray(d[:start]); p = start
    while p < len(d):
        n = struct.unpack_from(">H", d, p)[0]; p += 2
        if n == 0: break
        out += lzo.decompress(bytes(d[p:p + n]), False, 0x10000); p += n
    return bytes(out)

def jxe_jar(work, fw, conv):
    jar = work / "MIBHMI.jar"
    if jar.exists(): return jar
    img = decompress_ifs(fw / FILES[0])
    off, size, h = JXE["MIBHMI"]; jxe = img[off:off + size]
    if hashlib.sha256(jxe).hexdigest() != h: raise SystemExit("MIBHMI.jxe fingerprint mismatch")
    (work / "MIBHMI.jxe").write_bytes(jxe)
    run(sys.executable, Path(conv) / "src" / "jxe2jar.py", work / "MIBHMI.jxe", jar)
    return jar

def asm(work):
    jars = []
    for name, want in ASM.items():
        p = work / f"{name}-9.7.jar"
        if not p.exists():
            urllib.request.urlretrieve(f"https://repo1.maven.org/maven2/org/ow2/asm/{name}/9.7/{name}-9.7.jar", p)
        if want and sha(p) != want: raise SystemExit(f"{p} checksum mismatch")
        jars.append(p)
    return os.pathsep.join(map(str, jars))

def main():
    ap = argparse.ArgumentParser(); ap.add_argument("--jxe2jar", required=True); ap.add_argument("--work", default=REPO / ".work")
    ap.add_argument("--out", default=REPO / "dist"); a = ap.parse_args()
    work = Path(a.work).resolve(); work.mkdir(exist_ok=True); out = Path(a.out).resolve()
    fw = extract(work); mib = jxe_jar(work, fw, a.jxe2jar); asmcp = asm(work)
    dsi = fw / FILES[1]; foun = fw / FILES[2]
    b = work / "b"; shutil.rmtree(b, ignore_errors=True)
    for d in ("tool", "modern", "legacy", "woven", "tmod", "tleg", "pmod", "pleg", "oemraw", "marked"): (b / d).mkdir(parents=True)
    oem = os.pathsep.join(map(str, (mib, dsi)))
    javac8 = ["javac", "-nowarn", "-source", "8", "-target", "8", "-bootclasspath", foun]
    run("javac", "-nowarn", "-cp", asmcp, "-d", b / "tool", SRC / "LegacyClassfile.java", SRC / "WeaveActive.java", SRC / "MarkOverlay.java",
        REPO / "tools" / "LinkCheck.java", REPO / "tools" / "VerifyOverlay.java")
    tool = os.pathsep.join(map(str, (b / "tool", asmcp)))
    run(*javac8, "-cp", oem, "-d", b / "modern", *sorted((SRC / "active").rglob("*.java")))
    run("java", "-cp", tool, "LegacyClassfile", b / "modern", b / "legacy", stdout=subprocess.DEVNULL)
    run("java", "-cp", tool, "WeaveActive", mib, dsi, b / "woven")
    # tests: router core + self tests (as shipped in v0.9), compiled the same way
    router = sorted((SRC / "router").rglob("*.java"))
    run(*javac8, "-cp", os.pathsep.join(map(str, (oem, b / "modern"))), "-d", b / "tmod", *router, SRC / "ActiveSelfTest.java", SRC / "ActiveClassProbe.java")
    run("java", "-cp", tool, "LegacyClassfile", b / "tmod", b / "tleg", stdout=subprocess.DEVNULL)
    # passive class-precedence probe (classes.sh): marker interface on the two exact OEM key classes
    run(*javac8, "-d", b / "pmod", SRC / "PassiveMarker.java", SRC / "HmiClassProbe.java")
    run("java", "-cp", tool, "LegacyClassfile", b / "pmod", b / "pleg", stdout=subprocess.DEVNULL)
    with zipfile.ZipFile(mib) as z:
        for c in ("de/vw/mib/asl/internal/system/keypanel/lock/KeyLockServiceImpl", "de/vw/mib/asl/internal/system/util/SystemKeyUtil"):
            raw = b / "oemraw" / (c.rsplit("/", 1)[1] + ".class"); raw.write_bytes(z.read(c + ".class"))
            run("java", "-cp", tool, "MarkOverlay", raw, b / "marked", stdout=subprocess.DEVNULL)
    out.mkdir(parents=True, exist_ok=True); pk = out / "projectionkeys"; shutil.rmtree(pk, ignore_errors=True); pk.mkdir()
    def jar(name, root, *entries):
        with zipfile.ZipFile(pk / name, "w", zipfile.ZIP_DEFLATED) as z:
            for base in entries:
                for f in sorted((root / base).rglob("*.class") if (root / base).is_dir() else [root / base]):
                    zadd(z, f, f.relative_to(root).as_posix())
    jar("ProjectionKeysActive_EXPERIMENTAL.jar", b / "legacy", "projectionkeys")
    with zipfile.ZipFile(pk / "ProjectionKeysActive_EXPERIMENTAL.jar", "a", zipfile.ZIP_DEFLATED) as z:
        for f in sorted((b / "woven").rglob("*.class")): zadd(z, f, f.relative_to(b / "woven").as_posix())
    t = b / "tleg"
    jar("RouterCore.jar", t, "OemSessionGate.class", "ProjectionDispatcher.class", "ProjectionDispatcher$Host.class", "ProjectionDispatcher$State.class", "de", "projectionkeys")
    jar("RouterSelfTest.jar", t, *[p.name for p in t.glob("PkRouterSelfTest*.class")], "AARecorder.class", "CPRecorder.class")
    jar("ActiveSelfTest.jar", t, *[p.name for p in t.glob("Active*.class")])
    jar("HmiClassProbe.jar", b / "pleg", "projectionkeys/probe/HmiClassProbe.class")
    jar("HmiPassiveOverlay.jar", b / "pleg", "projectionkeys/probe/PassiveMarker.class")
    with zipfile.ZipFile(pk / "HmiPassiveOverlay.jar", "a", zipfile.ZIP_DEFLATED) as z:
        for f in sorted((b / "marked").rglob("*.class")): zadd(z, f, f.relative_to(b / "marked").as_posix())
    overlay = pk / "ProjectionKeysActive_EXPERIMENTAL.jar"
    cp = os.pathsep.join(map(str, (mib, dsi, foun)))
    run("java", "-cp", tool, "LinkCheck", overlay, cp, "--reflect", *(REPO / "tools" / "reflect.txt").read_text().split())
    run("java", "-cp", tool, "VerifyOverlay", overlay, cp)
    hostcp = os.pathsep.join(map(str, (pk / "ActiveSelfTest.jar", pk / "RouterSelfTest.jar", pk / "RouterCore.jar", overlay, dsi)))
    run("java", "-cp", hostcp, "ActiveSelfTest"); run("java", "-cp", hostcp, "PkRouterSelfTest")
    # integration test against the real converted OEM key classes (woven overlay first on the class path)
    itcp = os.pathsep.join(map(str, (overlay, mib, dsi)))
    (b / "it").mkdir()
    run("javac", "-nowarn", "-cp", itcp, "-d", b / "it", REPO / "tools" / "it" / "OemKeyPathIT.java", stderr=subprocess.DEVNULL)
    run("java", "-cp", os.pathsep.join((str(b / "it"), itcp)), "OemKeyPathIT")
    run("java", "-Dprojectionkeys.modefile=/sdc1/projectionkeys/mode.txt", "-cp", os.pathsep.join((str(b / "it"), itcp)), "OemKeyPathIT")
    for s in SD_SCRIPTS: shutil.copyfile(REPO / "projectionkeys" / s, pk / s)
    (pk / "mode.txt").write_bytes(b"OFF\n")
    sums = "".join(f"{sha(p)}  {p.name}\n" for p in sorted(pk.iterdir()))
    (pk / "SHA256SUMS.txt").write_text(sums); print(sums); print("PK_BUILD_PASS", pk)

if __name__ == "__main__": main()
