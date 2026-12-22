| Config | nDCG@10 | MRR | MRR (grade 2) | Recall@10 (pool) | P@10 |
|---|---|---|---|---|---|
| dense | 0.634 | 0.935 | 0.645 | 0.317 | 0.807 |
| sparse | 0.434 | 0.678 | 0.468 | 0.215 | 0.547 |
| hybrid | 0.609 | 0.918 | 0.655 | 0.295 | 0.749 |
| hybrid_rerank | 0.652 | 0.872 | 0.645 | 0.328 | 0.797 |

Queries used: 59 of 60; excluded (no relevant doc in pool): ['Q036']
Labels: LLM-assisted, judge = Claude (Sonnet). Recall is pool-based.
