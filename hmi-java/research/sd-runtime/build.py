"""Build the isolated demo; requires JDK 17+ and ASM 9.7 supplied by the owner."""
from pathlib import Path
import argparse, os, subprocess, tempfile
P=Path(__file__).resolve().parent
p=argparse.ArgumentParser();p.add_argument('asm',type=Path);p.add_argument('--dsi',type=Path);a=p.parse_args()
asm=a.asm.resolve();dsi=a.dsi.resolve() if a.dsi else None
if not asm.is_file():raise SystemExit('Missing ASM jar')
def run(*args):subprocess.run([str(x) for x in args],check=True,cwd=P)
with tempfile.TemporaryDirectory() as td:
 b=Path(td); modern=b/'modern';legacy=b/'legacy';tool=b/'tool'; test=b/'test'
 for d in (modern,legacy,tool,test):d.mkdir()
 run('javac','--release','8','-d',modern,*[P/'source'/f'{n}.java' for n in ('Module','Runtime','Telemetry','Demo')])
 run('javac','-cp',asm,'-d',tool,P/'source'/'LegacyClassfile.java')
 run('java','-cp',os.pathsep.join(map(str,(tool,asm))),'LegacyClassfile',modern,legacy)
 run('jar','cf',P/'sdruntime'/'Runtime.jar','-C',legacy,'sdruntime')
 run('jar','cf',P/'sdruntime'/'VehicleMonitor.jar','-C',legacy,'vehiclemonitor')
 run('java','-cp',os.pathsep.join(map(str,(P/'sdruntime'/'Runtime.jar',P/'sdruntime'/'VehicleMonitor.jar'))),'sdruntime.Runtime','demo')
 if dsi:
  run('javac','--release','8','-cp',os.pathsep.join(map(str,(dsi,modern))),'-d',test,P/'source'/'DsiSnapshot.java',P/'source'/'DsiSnapshotTest.java')
  run('java','-cp',os.pathsep.join(map(str,(test,modern,dsi))),'vehiclemonitor.DsiSnapshotTest')
