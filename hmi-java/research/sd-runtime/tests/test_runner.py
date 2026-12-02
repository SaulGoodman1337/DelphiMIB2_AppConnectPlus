"""Linux mock of SD paths and J9 invocation. Never touches a QNX target."""
from pathlib import Path
import tempfile, subprocess, shutil
P=Path(__file__).resolve().parents[1]
count=0
for slot in ('sdc1','sdc2'):
 for scenario in ('unarmed','invalid','consumed','missingjar','missingj9','success','j9fail','autorun_unarmed','autorun_success','mvfail'):
  with tempfile.TemporaryDirectory() as td:
   root=Path(td); sd=root/slot; shutil.copytree(P/'sdruntime',sd/'sdruntime'); d=sd/'sdruntime'; j9=root/'ifs2/j9'; j9.parent.mkdir(); j9.write_text('#!/bin/sh\nprintf "mock J9\\n"\nexit '+('7' if scenario=='j9fail' else '0')+'\n');j9.chmod(0o755)
   bin=root/'bin';bin.mkdir();(bin/'ksh').symlink_to('/bin/bash')
   if scenario=='mvfail':
    (bin/'mv').write_text('#!/bin/sh\nexit 9\n');(bin/'mv').chmod(0o755)
   def adapt(p):
    p.write_text(p.read_text().replace('/sdc1',td+'/sdc1').replace('/sdc2',td+'/sdc2').replace('/ifs2',td+'/ifs2'))
   adapt(d/'run.sh'); shutil.copy(P/'delphi.sh',sd/'delphi.sh'); adapt(sd/'delphi.sh')
   if scenario not in ('unarmed','autorun_unarmed','autorun_success'):(d/'RUN_ONCE.txt').write_text(('bad' if scenario=='invalid' else 'DEMO_AFTER_BACKUP')+'\n')
   if scenario=='autorun_success':(d/'AUTORUN_TEST.txt').touch()
   if scenario=='consumed':(d/'CONSUMED.txt').touch()
   if scenario=='missingjar':(d/'VehicleMonitor.jar').unlink()
   if scenario=='missingj9':j9.unlink()
   command=['/bin/bash',str(sd/'delphi.sh'),str(sd)+'/'] if scenario.startswith('autorun') else ['/bin/bash',str(d/'run.sh'),'demo']
   r=subprocess.run(command,capture_output=True,text=True,env={'PATH':str(bin)+':/usr/bin:/bin'},timeout=5)
   expect={'unarmed':0,'invalid':3,'consumed':3,'missingjar':4,'missingj9':4,'success':0,'j9fail':7,'autorun_unarmed':0,'autorun_success':0,'mvfail':3}[scenario]
   assert r.returncode==expect,(slot,scenario,r)
   started=scenario in ('success','j9fail')
   assert (d/'AUTORUN_RESULT.txt').exists()==(scenario=='autorun_success')
   assert ('mock J9' in r.stdout)==started,(scenario,r)
   if started:
    assert (d/'CONSUMED.txt').exists() and not (d/'RUN_ONCE.txt').exists()
    r2=subprocess.run(command,capture_output=True,text=True,env={'PATH':str(bin)+':/usr/bin:/bin'},timeout=5)
    assert r2.returncode==0 and 'mock J9' not in r2.stdout
   count+=1
   print('PASS',slot,scenario)
print('PASS',count,'mock cases')
