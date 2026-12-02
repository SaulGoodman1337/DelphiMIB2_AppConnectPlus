"""Compares the radio fixes in gps.log (arrival time, monotonic) with the phone GNSS track of the
AA-Fahrzeug app (handy-gps.log). Run from the log folder (needs log/gps.log and handy/handy-gps.log):
  python3 gps_latency.py <gps.log run index> <offset: phone seconds of day = radio s + offset>
The offset comes from messages seen on both sides (aalink.log L lines / app debug.log).
Prints how many seconds the phone position is ahead of the radio position, along the track."""
import re,math,sys,datetime as dt,statistics as st
def I(v):
    try: return int(v)
    except: return 0
runs=[];cur=None
for l in open('log/gps.log',errors='replace'):
    if re.match(r'^(\d+\.\d+ )?B ',l): cur=[];runs.append(cur);continue
    m=re.match(r'^(\d+\.\d+) L (.*)',l)
    if m and cur is not None:
        d=dict(kv.split('=',1) for kv in m.group(2).split() if '=' in kv); d['t']=float(m.group(1)); cur.append(d)
r=runs[int(sys.argv[1])]
OFF=float(sys.argv[2])   # phone seconds of day = radio_t + OFF
ph=[]
for l in open('handy/handy-gps.log',errors='replace'):
    m=re.match(r'^(\S+) (\S+) fix t=(\S+) (\S+) .*spd=(\S+) brg=(\S+) .*lat=(\S+) lon=(\S+)',l)
    if m and m.group(3)=='2026-12-02':
        h,mi,s=m.group(4).split(':'); t=int(h)*3600+int(mi)*60+float(s)
        h,mi,s=m.group(2).split(':'); tl=int(h)*3600+int(mi)*60+float(s)
        ph.append((t,float(m.group(7)),float(m.group(8)),float(m.group(5)) if m.group(5)!="-" else 0.0,tl))
print('phone fixes', len(ph), 'from', ph[0][0]/3600, 'to', ph[-1][0]/3600, 'phone delivery delay median', st.median(p[4]-p[0] for p in ph))
print('radio run t', r[0]['t'], r[-1]['t'], '-> phone h', (r[0]['t']+OFF)/3600, (r[-1]['t']+OFF)/3600)
def pos(t):
    import bisect
    i=bisect.bisect([p[0] for p in ph],t)
    if i==0 or i>=len(ph) or ph[i][0]-ph[i-1][0]>1.5: return None
    a,b=ph[i-1],ph[i]; f=(t-a[0])/(b[0]-a[0])
    return a[1]+f*(b[1]-a[1]), a[2]+f*(b[2]-a[2]), a[3]+f*(b[3]-a[3])
res=[]
for d in r:
    v=I(d['kmh10'])/36.0
    if v<8: continue
    p=pos(d['t']+OFF)
    if not p: continue
    lat=float(d['lat']); lon=float(d['lon']); brg=math.radians(I(d['brg']))
    # along-track offset of phone position relative to radio position (m), positive = phone ahead
    dn=(p[0]-lat)*111320; de=(p[1]-lon)*111320*math.cos(math.radians(lat))
    along=dn*math.cos(brg)+de*math.sin(brg); cross=-dn*math.sin(brg)+de*math.cos(brg)
    lead=I(d['d'])/1000.0
    res.append((d['t'],along,cross,v,lead))
print('samples',len(res))
if res:
    lag_sent=[a/v for t,a,c,v,l in res]; lag_raw=[(a+l)/v for t,a,c,v,l in res]
    q=lambda x,p: sorted(x)[int(len(x)*p)]
    print('phone ahead of SENT radio pos: s  p10/med/p90', round(q(lag_sent,.1),2), round(st.median(lag_sent),2), round(q(lag_sent,.9),2))
    print('phone ahead of RAW radio fix:  s  p10/med/p90', round(q(lag_raw,.1),2), round(st.median(lag_raw),2), round(q(lag_raw,.9),2))
    print('cross track m med/p90 abs', round(st.median(abs(c) for t,a,c,v,l in res),1), round(q([abs(c) for t,a,c,v,l in res],.9),1))
