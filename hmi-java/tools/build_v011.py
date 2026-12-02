#!/usr/bin/env python3
"""ProjectionKeys 0.11 (bundle variant) build. Run tools/build.py first; this reuses its --work directory.
Output: <out>/projectionkeys/ SD folder with the TestInterface jar copy, patched bundles.properties, install/uninstall scripts."""
import argparse, hashlib, os, shutil, subprocess, tarfile, zipfile
from pathlib import Path

REPO = Path(__file__).resolve().parents[1]
TS = (2026, 11, 28, 0, 0, 0)
TI = "extbin/apps.tmp/hmi/HMI/jar/TestInterface-H29.319.115.jar"
BP = "extbin/apps.tmp/hmi/HMI/config/bundles.properties"

def run(*a, **k):
    print("+", " ".join(map(str, a))); subprocess.run(list(map(str, a)), check=True, **k)

def zadd(z, data, name):
    i = zipfile.ZipInfo(name, TS); i.compress_type = zipfile.ZIP_DEFLATED; i.external_attr = 0o644 << 16; z.writestr(i, data)

def main():
    ap = argparse.ArgumentParser(); ap.add_argument("--work", default=REPO / ".work"); ap.add_argument("--out", default=REPO / "dist")
    a = ap.parse_args(); work = Path(a.work).resolve(); out = Path(a.out).resolve()
    fw = work / "fw"; mib = work / "MIBHMI.jar"; dsi = fw / "extbin/apps.tmp/jar/dsiifc.jar"
    foun = fw / "extbin/apps.tmp/J9/lib/jclFoundation11/classes.zip"; tool = os.pathsep.join(map(str, [work / "b" / "tool"] + sorted(work.glob("asm*.jar"))))
    with tarfile.open(REPO / "firmware" / "EXTBIN_APPS.bin") as t:
        for m in (TI, BP):
            if not (fw / m).exists(): t.extract(m, fw)
    b = work / "b11"; shutil.rmtree(b, ignore_errors=True); (b / "mod").mkdir(parents=True); (b / "leg").mkdir()
    src = [REPO / "source/active/projectionkeys/active/ActiveSwitch.java", REPO / "source/active/projectionkeys/active/CategorySender.java"]
    src += sorted(p for p in (REPO / "source/bundle").rglob("*.java"))
    run("javac", "-nowarn", "-source", "8", "-target", "8", "-bootclasspath", foun, "-cp", os.pathsep.join(map(str, (mib, dsi))), "-d", b / "mod", *src)
    run("java", "-cp", tool, "LegacyClassfile", b / "mod", b / "leg", stdout=subprocess.DEVNULL)
    pk = out / "projectionkeys"; shutil.rmtree(pk, ignore_errors=True); pk.mkdir(parents=True)
    ours = sorted(p for p in (b / "leg").rglob("*.class") if not p.name.startswith(("BundleProbe", "ProbeActivator")))
    mine = b / "PK011-classes.jar"
    with zipfile.ZipFile(mine, "w") as z:
        for p in ours: zadd(z, p.read_bytes(), p.relative_to(b / "leg").as_posix())
    cp = os.pathsep.join(map(str, (mib, dsi, foun)))
    run("java", "-cp", tool, "LinkCheck", mine, cp, "--reflect", "de/vw/mib/asl/api/system/ASLSystemFactory#systemKeyPanelHandlingInstance")
    run("java", "-cp", tool, "VerifyOverlay", mine, cp)
    # TestInterface copy: every original entry byte for byte, plus our classes
    with zipfile.ZipFile(fw / TI) as zi, zipfile.ZipFile(pk / "TestInterface-PK.jar", "w") as zo:
        names = set()
        for i in zi.infolist(): zo.writestr(i, zi.read(i.filename)); names.add(i.filename)
        for p in ours:
            n = p.relative_to(b / "leg").as_posix(); assert n not in names, n; zadd(zo, p.read_bytes(), n)
    shutil.copyfile(fw / TI, pk / "TestInterface-H29.319.115.jar.orig")
    bp = (fw / BP).read_bytes(); assert bp.count(b"Bundle.Startup.Lateload = 61,62,75,70,71") == 1 and b"Bundle.Name.99" not in bp
    nl = b"\r\n" if b"\r\n" in bp else b"\n"
    pbp = bp.replace(b"Bundle.Startup.Lateload = 61,62,75,70,71", b"Bundle.Startup.Lateload = 61,62,75,70,71,99")
    pbp += nl + b"# ProjectionKeys 0.11 (remove these lines and the ,99 above to undo)" + nl + b"Bundle.Name.99 = ProjectionKeys" + nl + b"Bundle.Activator.99 = projectionkeys.bundle.PkActivator" + nl
    (pk / "bundles.properties.pk").write_bytes(pbp); (pk / "bundles.properties.orig").write_bytes(bp)
    for s in ("install.sh", "uninstall.sh"): shutil.copyfile(REPO / "tools/v0.11" / s, pk / s)
    (pk / "mode.txt").write_bytes(b"ACTIVE\n")
    sums = "".join(f"{hashlib.sha256(p.read_bytes()).hexdigest()}  {p.name}\n" for p in sorted(pk.iterdir()) if p.is_file())
    (pk / "SHA256SUMS.txt").write_text(sums); print(sums)

if __name__ == "__main__": main()
