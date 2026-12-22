# Evaluation plan (offline, LLM-assisted labels, judge = Claude)

Branch: `eval/retrieval-metrics`. All new files live under `/eval`. No production code is changed.

## What I found
- Qdrant collection `movies` (46,923 points, named vectors `dense` 1024-d cosine + `sparse`) is in the
  `whattowatch-qdrant-1` container (host port **6335**). It was stopped; I started it (`docker start`).
  Port 6333 is a *different* container (`tinyrag_qdrant`) that holds a stale 1-point `movies` collection. Not used.
- Search logic: `ai-service/app/services/retrieval.py::search_movies` (modes dense / sparse / hybrid(RRF k=60),
  optional rerank over `candidate_k=50` hybrid candidates with `BAAI/bge-reranker-v2-m3`, fp16 on GPU, batch_size=8).
  Query embedding: BGE-M3, `max_length=128`, batch 1, fp16. `embed_query` has an `lru_cache`:
  latency script must clear it for every timed call.
- The reranker document is `Title + Genres + Keywords` (no overview). Noted as a limitation.
- Qdrant payload has no overview/cast. Judge metadata comes from `data/processed/movies_with_mysql_ids.jsonl`
  (overview, cast, directors, keyed by `movie_id`).
- Existing `data/scripts/evaluate_retrieval.py` runs modes over HTTP and computes P@K/MRR/nDCG, but requires every hit
  of all modes to be judged and has no labels. I reuse its idea (gain 2^g-1, nDCG) but call `search_movies` in-process
  to avoid HTTP noise. Labels file is mine (pooling).
- GPU: RTX 3050 Laptop 4 GB.

## Metrics
1. Quality: pooling (top-20 of 4 configs, merged, deduped) -> judges grade 0/1/2 blind to config -> qrels.
   nDCG@10 (gain 2^g-1, ideal DCG from the judged pool), MRR (first rel>=1; also reported with rel=2), Recall@10
   (relevant = grade>=1, denominator = relevant docs in the pool; **pool-based**, so it is a relative Recall).
   Queries with zero relevant docs in pool are excluded and counted.
2. Latency: end-to-end `search_movies` in-process (embedding cache cleared, + Qdrant + rerank), 10 warm-up discarded,
   3 repetitions of ~60 queries, p50/p95 for dense, hybrid, hybrid+rerank. Runs alone.
