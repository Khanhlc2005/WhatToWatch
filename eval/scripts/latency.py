"""End-to-end latency of search_movies (embedding + Qdrant + rerank). Run ALONE. Embedding lru_cache cleared before every call."""
import csv, json, pathlib, platform, statistics, subprocess, sys, time
ROOT = pathlib.Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT.parent / "ai-service"))
import torch
from app.schemas.retrieval import MovieSearchRequest
from app.services import retrieval, embedding
queries = [json.loads(l)["query"] for l in open(ROOT / "queries.jsonl", encoding="utf-8") if l.strip()]
reranked_counts = []
_orig = retrieval.score_pairs
def _wrap(q, docs): reranked_counts.append(len(docs)); return _orig(q, docs)
retrieval.score_pairs = _wrap  # measurement only: records candidates count
MODES = {"dense": dict(mode="dense"), "hybrid": dict(mode="hybrid"),
         "hybrid_rerank": dict(mode="hybrid", rerank=True, candidate_k=50)}
def run(q, cfg):
    embedding.embed_query.cache_clear()
    t = time.perf_counter(); retrieval.search_movies(MovieSearchRequest(query=q, limit=10, **cfg))
    return (time.perf_counter() - t) * 1000
for i in range(10):  # warm-up, discarded (loads models, CUDA kernels, caches)
    for cfg in MODES.values(): run(queries[i], cfg)
reranked_counts.clear()
times = {m: [] for m in MODES}
for rep in range(3):
    for m, cfg in MODES.items():
        for q in queries: times[m].append(run(q, cfg))
def pct(x, p): x = sorted(x); return x[min(len(x) - 1, int(round(p / 100 * (len(x) - 1))))]
gpu = torch.cuda.get_device_name(0)
rows = []
for m, t in times.items():
    rows.append(dict(config=m, n_calls=len(t), p50_ms=round(statistics.median(t), 1), p95_ms=round(pct(t, 95), 1),
                     mean_ms=round(statistics.mean(t), 1), candidates_reranked=(statistics.mean(reranked_counts) if m == "hybrid_rerank" else 0),
                     gpu=gpu, embedding_device=str(embedding.get_embedding_model().device if hasattr(embedding.get_embedding_model(), "device") else "cuda"),
                     fp16=True, cpu=platform.processor() or platform.machine()))
with open(ROOT / "results/latency.csv", "w", newline="") as f:
    w = csv.DictWriter(f, fieldnames=list(rows[0])); w.writeheader(); w.writerows(rows)
json.dump(times, open(ROOT / "results/latency_raw.json", "w"))
for r in rows: print(r)
