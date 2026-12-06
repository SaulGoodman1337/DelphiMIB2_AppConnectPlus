import os,re,shutil,sys
src,dst=sys.argv[1],sys.argv[2]
TOOLS={'aa','cp','hmi-ext','starter','menu','backup','btaudio','btpers','chipid','cpupin','dcan2','diaglog','hmilat','reboot'}
DROP={'mods/aaapp','mods/aaapp.cfg','mods/ENABLE_AAAPP'}
CFGMAP={'mods/aa/aa.cfg':'mods/config/aa.cfg','mods/aa/radio.txt':'mods/config/radio.txt','mods/cp/cp.cfg':'mods/config/cp.cfg',
 'mods/aacar.cfg':'mods/config/aacar.cfg','mods/aanav.cfg':'mods/config/aanav.cfg','mods/aakeys.cfg':'mods/config/aakeys.cfg'}
moves=[]
for root,dirs,files in os.walk(src):
    for f in files:
        rel=os.path.relpath(os.path.join(root,f),src)
        if rel=='SHA256SUMS.txt' or rel.startswith('mods/log/'): continue
        if any(rel==d or rel.startswith(d+'/') for d in DROP): continue
        p=rel.split('/')
        if rel in CFGMAP: new=CFGMAP[rel]
        elif p[0]=='ssh': new='mods/bin/ssh/'+'/'.join(p[1:])
        elif p[0]=='mods' and len(p)==2 and re.match(r'^[A-Z][A-Z0-9_]*$',p[1]): new='mods/config/schalter/'+p[1]
        elif p[0]=='mods' and len(p)>2 and p[1] in TOOLS: new='mods/bin/'+'/'.join(p[1:])
        else: new=rel
        moves.append((rel,new))
for a,b in moves:
    os.makedirs(os.path.dirname(os.path.join(dst,b)),exist_ok=True)
    shutil.copy2(os.path.join(src,a),os.path.join(dst,b))
os.makedirs(os.path.join(dst,'mods/log'),exist_ok=True)
for a,b in sorted(moves):
    if a!=b: print(a,'->',b)
