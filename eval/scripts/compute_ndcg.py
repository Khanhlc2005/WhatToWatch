"""Merge judge outputs -> qrels.jsonl, compute nDCG@10 / MRR / Recall@10 per config.
Labels: LLM-assisted, judge = Claude (Sonnet). Recall is POOL-based (relevant = grade>=1 within pool)."""
import csv, glob, json, math, pathlib, statistics
ROOT = pathlib.Path(__file__).resolve().parents[1]
CONFIGS = ["dense", "sparse", "hybrid", "hybrid_rerank"]
K = 10
qrels = {}
for f in sorted(glob.glob(str(ROOT / "judge_out/batch_*.jsonl"))):
    for l in open(f, encoding="utf-8"):
        if l.strip():
            d = json.loads(l); assert d["id"] not in qrels, d["id"]; qrels[d["id"]] = d
with open(ROOT / "qrels.jsonl", "w", encoding="utf-8") as f:
    for k, v in qrels.items(): f.write(json.dumps(v, ensure_ascii=False) + "\n")
pools = [json.loads(l) for l in open(ROOT / "pools_private.jsonl", encoding="utf-8") if l.strip()]
missing = [f'{p["qid"]}:{i["movie_id"]}' for p in pools for i in p["items"] if f'{p["qid"]}:{i["movie_id"]}' not in qrels]
assert not missing, f"unjudged items: {missing[:5]} ({len(missing)})"
def dcg(gs): return sum((2 ** g - 1) / math.log2(i + 2) for i, g in enumerate(gs))
per = {c: [] for c in CONFIGS}; excluded = []
for p in pools:
    grade = {i["movie_id"]: qrels[f'{p["qid"]}:{i["movie_id"]}']["grade"] for i in p["items"]}
    nrel = sum(1 for g in grade.values() if g >= 1)
    if nrel == 0: excluded.append(p["qid"]); continue
    ideal = dcg(sorted(grade.values(), reverse=True)[:K])
    for c in CONFIGS:
        ranked = sorted((i for i in p["items"] if i["ranks"][c] is not None), key=lambda i: i["ranks"][c])
        gs = [grade[i["movie_id"]] for i in ranked]
        top = gs[:K]
        rr = next((1 / (r + 1) for r, g in enumerate(gs) if g >= 1), 0.0)
        rr2 = next((1 / (r + 1) for r, g in enumerate(gs) if g == 2), 0.0)
        per[c].append(dict(qid=p["qid"], ndcg=dcg(top) / ideal if ideal else 0, mrr=rr, mrr_g2=rr2,
                           recall=sum(1 for g in top if g >= 1) / nrel, p10=sum(1 for g in top if g >= 1) / K))
rows = []
for c in CONFIGS:
    m = lambda k: statistics.mean(r[k] for r in per[c])
    rows.append(dict(config=c, n_queries=len(per[c]), ndcg_at_10=round(m("ndcg"), 4), mrr=round(m("mrr"), 4),
                     mrr_grade2=round(m("mrr_g2"), 4), recall_at_10_pool=round(m("recall"), 4), precision_at_10=round(m("p10"), 4)))
(ROOT / "results").mkdir(exist_ok=True)
with open(ROOT / "results/ndcg.csv", "w", newline="") as f:
    w = csv.DictWriter(f, fieldnames=list(rows[0])); w.writeheader(); w.writerows(rows)
with open(ROOT / "results/ndcg_per_query.csv", "w", newline="") as f:
    w = csv.writer(f); w.writerow(["config", "qid", "ndcg", "mrr", "mrr_g2", "recall", "p10"])
    for c in CONFIGS:
        for r in per[c]: w.writerow([c, r["qid"], *(round(r[k], 4) for k in ("ndcg", "mrr", "mrr_g2", "recall", "p10"))])
md = "| Config | nDCG@10 | MRR | MRR (grade 2) | Recall@10 (pool) | P@10 |\n|---|---|---|---|---|---|\n"
md += "".join(f'| {r["config"]} | {r["ndcg_at_10"]:.3f} | {r["mrr"]:.3f} | {r["mrr_grade2"]:.3f} | {r["recall_at_10_pool"]:.3f} | {r["precision_at_10"]:.3f} |\n' for r in rows)
md += f"\nQueries used: {len(per['dense'])} of {len(pools)}; excluded (no relevant doc in pool): {excluded}\n"
md += "Labels: LLM-assisted, judge = Claude (Sonnet). Recall is pool-based.\n"
(ROOT / "results/ndcg.md").write_text(md); print(md)
# paired bootstrap CI for nDCG difference vs hybrid
import random; random.seed(42)
def ci(a, b):
    d = [x["ndcg"] - y["ndcg"] for x, y in zip(per[a], per[b])]
    bs = sorted(statistics.mean(random.choices(d, k=len(d))) for _ in range(5000))
    return round(statistics.mean(d), 4), round(bs[125], 4), round(bs[4874], 4)
with open(ROOT / "results/ndcg_bootstrap.txt", "w") as f:
    for a, b in [("hybrid_rerank", "hybrid"), ("hybrid", "dense"), ("hybrid_rerank", "dense")]:
        line = f"nDCG@10 {a} - {b}: mean diff, 95% CI = {ci(a, b)}"; print(line); f.write(line + "\n")
