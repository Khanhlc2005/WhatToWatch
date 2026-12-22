# Results: WhatToWatch retrieval evaluation

Labels: **LLM-assisted labels, judge = Claude** (Sonnet 5.5, `claude-sonnet-5-5`; 4 independent judge subagents, same model,
disjoint batches, blind to config, one fixed rubric `RUBRIC.md`). Offline evaluation only; production code untouched.
Lead agent was also Sonnet 5.5 (not a stronger model). Human verification (`my_grade`) is **pending**. A second blind Claude pass on the 357-item sample (column `claude_pass2`, same rubric, same model) agrees with the first pass: agreement 0.874, Cohen's kappa 0.811, weighted kappa 0.857, binary relevant/not agreement 0.952 (`results/kappa_claude_pass1_vs_pass2.txt`). This is self-consistency of the judge, NOT human agreement.

## 1. Retrieval quality (60 queries: 30 EN + 30 VI; 59 used, Q036 has no relevant doc in pool)
| Config | nDCG@10 | MRR | MRR (grade 2) | Recall@10 (pool-based) | P@10 |
|---|---|---|---|---|---|
| Dense | 0.634 | 0.935 | 0.645 | 0.317 | 0.807 |
| Sparse | 0.434 | 0.678 | 0.468 | 0.215 | 0.547 |
| Hybrid (RRF) | 0.609 | 0.918 | 0.655 | 0.295 | 0.749 |
| Hybrid + Rerank (top-50) | 0.652 | 0.872 | 0.645 | 0.328 | 0.797 |

Paired bootstrap (5,000 resamples, seed 42), nDCG@10 mean difference with 95% CI:
rerank - hybrid +0.043 [-0.028, +0.110]; hybrid - dense -0.025 [-0.065, +0.015]; rerank - dense +0.018 [-0.042, +0.075].
**All CIs include 0: dense, hybrid and hybrid+rerank are not statistically distinguishable on this set.** Only sparse is clearly worse.
Source: `results/ndcg.csv`, `ndcg_per_query.csv`, `ndcg_bootstrap.txt`.

## 2. Latency (end-to-end `search_movies`, limit=10, embedding cache cleared per call)
| Config | p50 (ms) | p95 (ms) | Candidates reranked |
|---|---|---|---|
| Dense | 20.3 | 29.1 | 0 |
| Hybrid (RRF) | 23.4 | 28.9 | 0 |
| Hybrid + Rerank | 364.0 | 440.2 | 50 |

180 timed calls per config (60 queries x 3 reps), 10 warm-up rounds discarded. Hardware: RTX 3050 Laptop 4 GB, GPU used for
BGE-M3 (fp16, batch 1, max_len 128) and bge-reranker-v2-m3 (fp16, batch 8, as in production). Qdrant local Docker (46,923 points).
**No other GPU/CPU-heavy job ran during measurement** (checked GPU 15 MiB, low load before the run; all agents finished).
Removing the reranker cuts p50 from 364 ms to 23 ms (about 15.6x) for a non-significant nDCG difference.
Source: `results/latency.csv`, `latency_raw.json`.

## Method
Pooling: top-20 of each of the 4 configs per query, merged and deduped (mean pool 39.7 docs, 2,381 judged items), shuffled into
60 batches without config info. Grades 0/1/2; nDCG gain 2^g-1, ideal DCG from the judged pool; relevant = grade>=1.

## Reproduce (from repo root; Qdrant `whattowatch-qdrant-1` on :6335)
```bash
cd ai-service
export QDRANT_URL=http://localhost:6335 EMBEDDING_DEVICE=cuda RERANKER_DEVICE=cuda; unset EMBEDDING_MODEL_PATH
export RERANKER_MODEL_PATH=<local copy of BAAI/bge-reranker-v2-m3>
.venv-gpu/bin/python ../eval/scripts/make_queries.py && .venv-gpu/bin/python ../eval/scripts/run_pools.py   # queries, pools, batches
# judging: judge_out/batch_XXX.jsonl (done by Claude subagents)
.venv-gpu/bin/python ../eval/scripts/compute_ndcg.py && .venv-gpu/bin/python ../eval/scripts/fill_manual_check.py
.venv-gpu/bin/python ../eval/scripts/latency.py      # run alone
.venv-gpu/bin/python ../eval/scripts/compute_kappa.py  # after filling my_grade
```

Tính lại bảng chất lượng từ nhãn đã lưu, không cần Qdrant hay GPU: `python eval/scripts/compute_ndcg.py` (từ thư mục gốc repo).

## Limitations
Single judge model; 60 queries; pool built only from these 4 configs (pool bias, and Recall is relative to the pool, not the catalog);
pool-based Recall@10 is low by construction; grades unverified by a human yet; the reranker input is Title+Genres+Keywords only
(no overview) in production, which may limit it; many actor/director queries retrieve poorly for all configs (title-token matches);
latency is in-process (no HTTP), single machine, queries are short.
