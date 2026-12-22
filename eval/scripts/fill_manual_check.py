import csv, json, pathlib
ROOT=pathlib.Path(__file__).resolve().parents[1]
ids=set(json.load(open(ROOT/"manual_check_ids.json")))
g={}
for l in open(ROOT/"qrels.jsonl",encoding="utf-8"):
    if l.strip():
        d=json.loads(l); g[d["id"]]=d["grade"]
rows=list(csv.DictReader(open(ROOT/"qrels_manual_check.csv",encoding="utf-8")))
miss=0
for r in rows:
    if r["id"] in g: r["llm_grade"]=g[r["id"]]
    else: miss+=1
with open(ROOT/"qrels_manual_check.csv","w",newline="",encoding="utf-8") as f:
    w=csv.DictWriter(f,fieldnames=["id","query","title","overview","llm_grade","my_grade"]); w.writeheader(); w.writerows(rows)
print("filled",len(rows)-miss,"missing",miss,"of",len(rows))
