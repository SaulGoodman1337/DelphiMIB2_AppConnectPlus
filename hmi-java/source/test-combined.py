"""Linux mock test of the SD scripts. Does not execute QNX or IBM J9."""
import pathlib, subprocess, tempfile, shutil, json, zipfile, struct, os
P=pathlib.Path(__file__).resolve().parents[1]
count=0
scenarios=[('ok',0,4,0,0,0),('no_listener',0,4,0,0,0),('status_error',1,4,3,0,0),('active_fail',1,4,0,0,0),('active_marker',1,4,0,0,0),('base_fail',1,1,0,7,99),('base_marker',1,1,0,4,99),('overlay_fail',1,2,0,7,99),('overlay_marker',1,2,0,4,99),('router_fail',1,3,0,0,7),('router_marker',1,3,0,0,4),('missing_oem',1,0,0,2,99),('missing_router_dsi',1,2,0,0,2),('missing_package',2,0,None,None,None)]
for shell in ['/bin/dash','/bin/bash']:
 for scenario,rc,n,status,classes,router in scenarios:
  with tempfile.TemporaryDirectory() as td:
   root=pathlib.Path(td); folder=root/'sdc2/projectionkeys'; shutil.copytree(P/'projectionkeys',folder); app=root/'extbin/apps'; hmi=app/'hmi/HMI'; lib=app/'J9/lib'; foun=lib/'jclFoundation11'; j9=root/'ifs2/j9'; bin=root/'bin'; bin.mkdir(); (bin/'ksh').symlink_to(shell)
   paths=[root/'ifs1/delphi.jxe',root/'ifs1/MIBHMI.jxe',hmi/'jar/TestInterface-H29.319.115.jar',lib/'charconv.zip',foun/'locale.zip',hmi/'jar/GEM.jar',hmi/'lib/bcprov-jdk14.jar',foun/'ext/j9jce.jar',app/'jar/dsiifc.jar']
   for f in paths: f.parent.mkdir(parents=True,exist_ok=True); f.touch()
   for f in folder.glob('*.sh'):
    f.write_text(f.read_text().replace('/ifs1/',td+'/ifs1/').replace('JAVA_HOME=/ifs2','JAVA_HOME='+td+'/ifs2').replace('/extbin/apps',str(app)))
   net=app/'usr/bin/netstat'; net.parent.mkdir(parents=True); net.write_text('''#!/bin/dash
case "$SCENARIO" in status_error) echo fail; exit 7;; no_listener) echo 'tcp4 0 0 *.23 *.* LISTEN';; *) echo 'tcp4 0 0 *.4477 *.* LISTEN';; esac
'''); net.chmod(0o755)
   j9.parent.mkdir(); j9.write_text('''#!/usr/bin/python3
import os,sys,json
with open(os.environ['LOG'],'a') as f: f.write(json.dumps(sys.argv[1:])+'\\n')
m=sys.argv[-1]; m='router' if m=='PkRouterSelfTest' else ('active' if m=='ActiveClassProbe' else m)
if os.environ['SCENARIO']==m+'_fail': sys.exit(7)
if os.environ['SCENARIO']==m+'_marker': print('fake marker PK_HMICLASS_PASS_BASE');sys.exit(0)
print('PK_ACTIVE_PASS_CLASSES\\nPK_ACTIVE_PASS_ISOLATED' if m=='active' else ('PK_ROUTER_PASS_DRY_RUN' if m=='router' else 'PK_HMICLASS_PASS_'+m.upper()))
'''); j9.chmod(0o755)
   if scenario=='missing_oem': paths[0].unlink()
   if scenario=='missing_router_dsi': paths[-1].unlink()
   if scenario=='missing_package': (folder/'RouterSelfTest.jar').unlink()
   log=root/'calls'; r=subprocess.run([shell,str(folder/'run-all.sh')],env={'PATH':str(bin),'SCENARIO':scenario,'LOG':str(log)},capture_output=True,text=True,timeout=10)
   calls=[json.loads(l) for l in log.read_text().splitlines()] if log.exists() else []
   assert (r.returncode,len(calls))==(rc,n) and not r.stderr,(scenario,r,calls)
   if status is not None:
    for key,value in [('STATUS',status),('CLASSES',classes),('ROUTER',router)]: assert f'PK_ALL_{key}_RC={value}' in r.stdout,(scenario,r.stdout)
   for i,a in enumerate(calls):
    assert '-Xmx12m' in a and '-jcl:foun11' in a
    assert '-Xbootclasspath:'+':'.join(map(str,paths if i==3 else paths[:-1])) in a
    assert ('-Xbootclasspath/p:'+str(folder/'HmiPassiveOverlay.jar') in a)==(i==1)
    if i==3: assert '-Xbootclasspath/p:'+str(folder/'ProjectionKeysActive_EXPERIMENTAL.jar') in a
    if i==2: assert a[-2:]==[str(folder/'RouterSelfTest.jar')+':'+str(folder/'RouterCore.jar')+':'+str(paths[-1]),'PkRouterSelfTest']
   count+=1; print('PASS',shell,scenario)
for jar in (P/'projectionkeys').glob('*.jar'):
 with zipfile.ZipFile(jar) as z:
  assert z.testzip() is None
  for n in z.namelist():
   if n.endswith('.class'): assert struct.unpack('>H',z.read(n)[6:8])[0]==46,(jar,n)
 print('PASS ZIP CRC / classfile 46',jar.name)
print('PASS',count,'combined shell scenarios; Linux mock, not QNX')
