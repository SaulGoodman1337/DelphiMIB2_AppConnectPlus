import re,sys
TOOLS='aa|cp|hmi-ext|starter|menu|backup|btaudio|btpers|chipid|cpupin|dcan2|diaglog|hmilat|reboot'
def xf(s):
    # variable paths
    s=re.sub(r'\$M/aa/aa\.cfg',r'$XCFG/aa.cfg',s)
    s=re.sub(r'\$M/aa/radio\.txt',r'$XCFG/radio.txt',s)
    s=re.sub(r'\$M/cp/cp\.cfg',r'$XCFG/cp.cfg',s)
    s=re.sub(r'\$M/(aacar|aanav|aakeys)\.cfg',r'$XCFG/\1.cfg',s)
    s=re.sub(r'\$M/('+TOOLS+r')(?![A-Za-z0-9_.-])',r'$XBIN/\1',s)
    s=re.sub(r'\$M/(?=[A-Z])',r'$XSW/',s)
    s=re.sub(r'\$M/\$1',r'$XSW/$1',s)
    s=s.replace('$SD/ssh/','$M/bin/ssh/')
    # literal texts
    s=re.sub(r'(?<![A-Za-z0-9_$])mods/aa/aa\.cfg','mods/config/aa.cfg',s)
    s=re.sub(r'(?<![A-Za-z0-9_$])mods/aa/radio\.txt','mods/config/radio.txt',s)
    s=re.sub(r'(?<![A-Za-z0-9_$])mods/cp/cp\.cfg','mods/config/cp.cfg',s)
    s=re.sub(r'(?<![A-Za-z0-9_$])mods/(aacar|aanav|aakeys)\.cfg',r'mods/config/\1.cfg',s)
    s=re.sub(r'(?<![A-Za-z0-9_$])mods/('+TOOLS+r')(?=/|\b)(?![.-])',r'mods/bin/\1',s)
    s=re.sub(r'(?<![A-Za-z0-9_$])mods/(?=[A-Z][A-Z0-9_]*)',r'mods/config/schalter/',s)
    # define X vars after M=$SD/mods assignments
    s=re.sub(r'^(\s*M=\$SD/mods)\s*$',r'\1; XCFG=$M/config; XSW=$M/config/schalter; XBIN=$M/bin',s,flags=re.M)
    return s
for p in sys.argv[1:]:
    t=open(p,newline='').read()
    n=xf(t)
    if n!=t: open(p,'w',newline='').write(n); print('changed',p)
