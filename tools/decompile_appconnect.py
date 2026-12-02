#!/usr/bin/env python3
"""Hash-checked per-ELF Ghidra export; no target execution, no recovered-source claims."""
import argparse, hashlib, json, os, re, subprocess, tempfile
from pathlib import Path, PurePosixPath

def sha(path):
    with path.open("rb") as f: return hashlib.file_digest(f,"sha256").hexdigest()
def main():
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument("inventory",type=Path);p.add_argument("ghidra",type=Path);p.add_argument("out",type=Path)
    p.add_argument("--only",help="regex selecting paths");p.add_argument("--timeout",type=int,default=5400)
    p.add_argument("--shard",type=int,default=0);p.add_argument("--shards",type=int,default=1)
    a=p.parse_args()
    info=json.loads((a.inventory/"inventory.json").read_text())
    rows=info["selected_elf"]; script=Path(__file__).resolve().parents[1]/"research/androidauto-oem/ghidra"
    if not 0 <= a.shard < a.shards: raise ValueError("Invalid shard")
    grouped={}
    for row in rows:
        if a.only and not re.search(a.only,row["path"],re.I): continue
        grouped.setdefault(row["sha256"],[]).append(row)
    groups=sorted(grouped.values(), key=lambda g: (0 if "/bin/" in g[0]["path"] else 1,g[0]["path"]))
    rows=[]
    for i,group in enumerate(groups):
        if i%a.shards!=a.shard: continue
        canonical=dict(group[0]);canonical["aliases"]=[r["path"] for r in group]
        for alias in group:
            alias_path=(a.inventory/"selected"/alias["path"]).resolve()
            if not alias_path.is_relative_to((a.inventory/"selected").resolve()) or sha(alias_path)!=alias["sha256"]: raise ValueError("Alias hash mismatch")
        rows.append(canonical)
    headless=a.ghidra/"support/analyzeHeadless"
    if not headless.is_file() or not (script/"ExportAndroidAuto.java").is_file():raise SystemExit("Ghidra/script missing")
    a.out.mkdir(parents=True,exist_ok=False); results=[]
    for row in rows:
        path=row["path"]
        if a.only and not re.search(a.only,path,re.I): continue
        rel=PurePosixPath(path)
        if rel.is_absolute() or ".." in rel.parts:raise ValueError("unsafe inventory path")
        src=(a.inventory/"selected"/path).resolve()
        if not src.is_relative_to((a.inventory/"selected").resolve()):raise ValueError("escaped inventory root")
        if not src.is_file() or sha(src)!=row["sha256"]:raise ValueError(f"Hash mismatch: {path}")
        name=hashlib.sha256(path.encode()).hexdigest()[:16]
        dest=(a.out/name).resolve();log=a.out/(name+".log")
        status={"path":path,"sha256":row["sha256"],"aliases":row["aliases"],"output":name}
        with tempfile.TemporaryDirectory() as td,log.open("w") as stream:
            cmd=["bash",str(headless.resolve()),td,"AppConnect","-import",str(src),"-scriptPath",str(script),"-postScript","ExportAndroidAuto.java",str(dest),"-analysisTimeoutPerFile","1800","-max-cpu","2"]
            try:
                run=subprocess.run(cmd,stdout=stream,stderr=subprocess.STDOUT,timeout=a.timeout)
                status["exit"]=run.returncode
            except subprocess.TimeoutExpired:status["exit"]="timeout"
        cov=dest/"coverage.txt"
        status["coverage"]=cov.read_text() if cov.is_file() else None
        status["status"]="exported" if status["exit"]==0 and cov.is_file() else "incomplete"
        results.append(status)
        (a.out/"coverage.json").write_text(json.dumps(results,indent=2)+"\n")
        print(status["status"],path,flush=True)
    if not results: raise SystemExit("No selected files")
    if any(r["status"]!="exported" for r in results):raise SystemExit("At least one export incomplete; see coverage.json")
if __name__=="__main__":main()
