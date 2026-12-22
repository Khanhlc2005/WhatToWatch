"""Run 4 configs per query (cached/resumable) -> pools_private.jsonl, judge batches, manual-check sample."""
import json, os, sys, random, csv, ast, pathlib
ROOT=pathlib.Path(__file__).resolve().parents[1]
REPO=ROOT.parent
os.environ.setdefault("QDRANT_URL","http://localhost:6335")
sys.path.insert(0,str(REPO/"ai-service")); os.chdir(REPO/"ai-service")
SEED=42
CONFIGS={"dense":dict(mode="dense"),"sparse":dict(mode="sparse"),"hybrid":dict(mode="hybrid"),
         "hybrid_rerank":dict(mode="hybrid",rerank=True,candidate_k=50)}
cache_p=ROOT/"results"/"search_cache.jsonl"; cache_p.parent.mkdir(exist_ok=True)
queries=[json.loads(l) for l in open(ROOT/"queries.jsonl",encoding="utf-8")]
cache={}
if cache_p.exists():
    for l in open(cache_p):
        d=json.loads(l); cache[(d["qid"],d["config"])]=d["hits"]
todo=[(q,c) for q in queries for c in CONFIGS if (q["qid"],c) not in cache]
if todo:
    from app.schemas.retrieval import MovieSearchRequest
    from app.services.retrieval import search_movies
    with open(cache_p,"a") as f:
        for q,c in todo:
            try:
                r=search_movies(MovieSearchRequest(query=q["query"],limit=20,**CONFIGS[c]))
            except Exception as e:
                print("FAIL",q["qid"],c,repr(e)); continue
            hits=[]; seen=set()
            for h in r.hits:
                if h.movie_id is None or h.movie_id in seen: continue
                seen.add(h.movie_id); hits.append({"movie_id":h.movie_id,"title":h.title,"score":h.score})
            cache[(q["qid"],c)]=hits
            f.write(json.dumps({"qid":q["qid"],"config":c,"hits":hits})+"\n"); f.flush()
missing=[(q["qid"],c) for q in queries for c in CONFIGS if (q["qid"],c) not in cache]
print("missing runs:",missing)
# pools
pools=[]; stats={}
for q in queries:
    items={}
    for c in CONFIGS:
        for r,h in enumerate(cache.get((q["qid"],c),[]),1):
            items.setdefault(h["movie_id"],{"movie_id":h["movie_id"],"title":h["title"],"ranks":{k:None for k in CONFIGS}})["ranks"][c]=r
    pools.append({"qid":q["qid"],"query":q["query"],"items":list(items.values())})
with open(ROOT/"pools_private.jsonl","w",encoding="utf-8") as f:
    for p in pools: f.write(json.dumps(p,ensure_ascii=False)+"\n")
# metadata
need={it["movie_id"] for p in pools for it in p["items"]}
meta={}
for l in open(REPO/"data/processed/movies_with_mysql_ids.jsonl",encoding="utf-8"):
    d=json.loads(l)
    try: mid=int(d["movie_id"])
    except Exception: continue
    if mid in need: meta[mid]=d
def lst(v):
    if isinstance(v,str):
        try: v=ast.literal_eval(v)
        except Exception: return []
    return v if isinstance(v,list) else []
def names(v,n=None):
    out=[x.get("name") if isinstance(x,dict) else str(x) for x in lst(v)]
    out=[x for x in out if x]; return out[:n] if n else out
items=[]; nometa=0
for p in pools:
    for it in p["items"]:
        d=meta.get(it["movie_id"])
        if d is None: nometa+=1; d={}
        items.append({"id":f'{p["qid"]}:{it["movie_id"]}',"query":p["query"],"title":d.get("title") or it["title"],
          "year":(d.get("release_date") or "")[:4] or d.get("imdb_year"),
          "overview":(d.get("overview") or "")[:600],"genres":names(d.get("genres")),
          "directors":names(d.get("directors")),"cast":names(d.get("cast"),6)})
rng=random.Random(SEED); rng.shuffle(items)
bd=ROOT/"judge_batches"; bd.mkdir(exist_ok=True)
for f in bd.glob("batch_*.jsonl"): f.unlink()
nb=(len(items)+39)//40; sz=-(-len(items)//nb)  # even batches ~40
for i in range(nb):
    with open(bd/f"batch_{i+1:03d}.jsonl","w",encoding="utf-8") as f:
        for it in items[i*sz:(i+1)*sz]: f.write(json.dumps(it,ensure_ascii=False)+"\n")
# manual check
rng2=random.Random(SEED); k=round(0.15*len(items)); samp=rng2.sample(items,k)
json.dump([s["id"] for s in samp],open(ROOT/"manual_check_ids.json","w"))
with open(ROOT/"qrels_manual_check.csv","w",newline="",encoding="utf-8") as f:
    w=csv.writer(f); w.writerow(["id","query","title","overview","llm_grade","my_grade"])
    for s in samp: w.writerow([s["id"],s["query"],s["title"],s["overview"],"",""])
sizes=[len(p["items"]) for p in pools]
print("queries",len(pools),"pool mean/min/max",sum(sizes)/len(sizes),min(sizes),max(sizes))
print("items",len(items),"batches",nb,"nometa",nometa,"manual",k)
# overlap
import itertools
cs=list(CONFIGS)
print("pairwise mean Jaccard of top20 sets:")
for a,b in itertools.combinations(cs,2):
    js=[]
    for q in queries:
        A={h["movie_id"] for h in cache.get((q["qid"],a),[])};B={h["movie_id"] for h in cache.get((q["qid"],b),[])}
        if A|B: js.append(len(A&B)/len(A|B))
    print(f" {a}-{b}: {sum(js)/len(js):.3f}")
print("mean unique-to-config items per query:")
for c in cs:
    u=[sum(1 for it in p["items"] if it["ranks"][c] and all(it["ranks"][o] is None for o in cs if o!=c)) for p in pools]
    print(f" {c}: {sum(u)/len(u):.2f}; mean hits {sum(len(cache.get((q['qid'],c),[])) for q in queries)/len(queries):.1f}")
