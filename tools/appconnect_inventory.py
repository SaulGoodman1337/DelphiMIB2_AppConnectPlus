#!/usr/bin/env python3
"""Read-only inventory of hash-locked Delphi EXTBIN_APPS; never run target code."""
import argparse, hashlib, json, os, re, shutil, subprocess, tarfile, tempfile, zipfile
from collections import defaultdict, deque
from pathlib import Path, PurePosixPath
EXPECTED="4241058e0d69dfdfaf1b0d7569b5cd42cf8db9c57037d3d6da6e3fbf91d6346c"
PAT=re.compile(r"android.?auto|car.?play|mirror.?link|app.?connect|projection|smartphone|autoreceiver|screenstream|iap2",re.I)
HMI=re.compile(r"mibmain|hmi|app.?connect|android.?auto|car.?play|mirror.?link|projection|smartphone",re.I)
def sha(p):
    with p.open("rb") as f: return hashlib.file_digest(f,"sha256").hexdigest()
def run(*a):
    p=subprocess.run(a,capture_output=True,text=True,errors="replace")
    return p.returncode,p.stdout,p.stderr
def safe(n):
    p=PurePosixPath(n)
    return bool(p.parts) and not p.is_absolute() and ".." not in p.parts
def main():
    ap=argparse.ArgumentParser(description=__doc__);ap.add_argument("image",type=Path);ap.add_argument("out",type=Path);a=ap.parse_args()
    if sha(a.image)!=EXPECTED: raise SystemExit("EXTBIN SHA mismatch (LFS pointer or wrong firmware)")
    a.out.mkdir(parents=True,exist_ok=False)
    reports=a.out/"reports";reports.mkdir(); selected=a.out/"selected";selected.mkdir()
    with tempfile.TemporaryDirectory() as td:
        tmp=Path(td); nodes={}; links={}; members=[]; hmi=[]
        with tarfile.open(a.image,"r:gz") as t:
            for i,m in enumerate(t):
                if not safe(m.name): raise ValueError(f"unsafe TAR name {m.name}")
                members.append({"path":m.name,"size":m.size,"type":m.type.decode("ascii",errors="replace"),"link":m.linkname})
                if m.issym() or m.islnk(): links[m.name]=m.linkname;continue
                if not m.isfile():continue
                f=t.extractfile(m)
                magic=f.read(4); ext=PurePosixPath(m.name).suffix.lower()
                if magic!=b"\x7fELF" and ext not in (".jar",".zip",".jxe",".class") and not HMI.search(m.name):continue
                p=tmp/str(i)
                with p.open("wb") as w:w.write(magic);shutil.copyfileobj(f,w)
                if magic==b"\x7fELF":
                    rc,dy,err=run("readelf","-dW",str(p));needed=re.findall(r"\(NEEDED\).*?\[([^]]+)\]",dy);soname=re.findall(r"\(SONAME\).*?\[([^]]+)\]",dy)
                    nodes[m.name]={"path":m.name,"size":m.size,"sha256":sha(p),"needed":needed,"soname":soname,"dynamic_status":rc,"temp":p}
                else:
                    matches=[]
                    if ext in (".jar",".zip"):
                        try:
                            with zipfile.ZipFile(p) as z: matches=[n for n in z.namelist() if HMI.search(n)][:1000]
                        except zipfile.BadZipFile: pass
                    if matches or HMI.search(m.name):
                        hmi.append({"path":m.name,"size":m.size,"sha256":sha(p),"matching_entries":matches,"format":ext})
                        dest=selected/m.name;dest.parent.mkdir(parents=True,exist_ok=True);shutil.copyfile(p,dest)
        byname=defaultdict(set)
        for n,d in nodes.items():
            for k in [PurePosixPath(n).name,*d["soname"]]:byname[k].add(n)
        import posixpath
        for n,target in links.items():
            if target.startswith("/"):continue
            resolved=posixpath.normpath(posixpath.join(posixpath.dirname(n),target))
            seen=set()
            while resolved in links and resolved not in seen:
                seen.add(resolved);resolved=posixpath.normpath(posixpath.join(posixpath.dirname(resolved),links[resolved]))
            if resolved in nodes:byname[PurePosixPath(n).name].add(resolved)
        seeds=sorted(n for n in nodes if PAT.search(PurePosixPath(n).name))
        if not any(PurePosixPath(n).name=="AndroidAuto" for n in seeds) or not any(PurePosixPath(n).name=="CarPlay" for n in seeds):raise ValueError("missing expected AppConnect executables")
        closure=set(seeds);todo=deque(seeds);missing=[];ambiguous=[];edges=[]
        while todo:
            n=todo.popleft()
            for dep in nodes[n]["needed"]:
                options=sorted(byname[dep]);edges.append({"from":n,"needed":dep,"candidates":options})
                if not options:missing.append({"from":n,"needed":dep})
                if len(options)>1:ambiguous.append({"from":n,"needed":dep,"candidates":options})
                for k in options:
                    if k not in closure:closure.add(k);todo.append(k)
        for n in sorted(closure):
            p=nodes[n]["temp"];dest=selected/n;dest.parent.mkdir(parents=True,exist_ok=True);shutil.copyfile(p,dest)
            ident=hashlib.sha256(n.encode()).hexdigest()[:16]
            for label,args in [("elf",["readelf","-aW"]),("symbols",["readelf","--dyn-syms","-W","--demangle"]),("strings",["strings","-a","-t","x"])]:
                rc,out,err=run(*args,str(p));(reports/f"{ident}.{label}.txt").write_text(f"path: {n}\nexit: {rc}\n{out}\n{err}")
            nodes[n]["report_prefix"]=ident
        result={"image_sha256":EXPECTED,"archive_entries":len(members),"all_elf_count":len(nodes),"seeds":seeds,"selected_elf_count":len(closure),"selected_elf":[{k:v for k,v in nodes[n].items() if k!="temp"} for n in sorted(closure)],"all_elf":[{k:v for k,v in d.items() if k!="temp"} for n,d in sorted(nodes.items())],"missing":missing,"ambiguous":ambiguous,"edges":edges,"hmi_candidates":hmi}
        (a.out/"inventory.json").write_text(json.dumps(result,indent=2)+"\n")
        (a.out/"archive-members.json").write_text(json.dumps(members,indent=2)+"\n")
        print(json.dumps({k:result[k] for k in ["archive_entries","all_elf_count","seeds","selected_elf_count","missing","ambiguous"]},indent=2))
if __name__=="__main__":main()
