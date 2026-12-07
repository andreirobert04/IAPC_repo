# Reranker evaluation – Story 4, Task 1

Run: `POST /retrieval-post/api/eval/rerank` (golden set `retrieval-post/src/main/resources/eval/rerank-golden-set.json`,
15 cinema questions, each labelled with the source that answers it; a chunk is relevant when its `source` matches).
Metrics are computed on the final top-K, before and after reranking the top-N vector candidates.

## Run 1 – 2026-12-07, `qwen2.5:1.5b`

Setup: MacBook (Apple silicon, 24 GB), Ollama, Qdrant with the cinema corpus (3 PDFs + 2 layout samples + 15 internet
sources), `nomic-embed-text` embeddings, top-N = 20, top-K = 6, reranker context 16k.

| Metric | Vector search only | After reranking |
|---|---|---|
| MRR@6 | **1.000** | 0.856 |
| recall@6 | **1.000** | 0.933 |
| average added latency | – | 3.4 s per question |
| reranker failures (fallback to vector order) | – | 1 / 15 |

Per question: the expected source was already rank 1 in vector search for all 15 questions. After reranking it stayed
rank 1 in 11 questions (one of them through the fallback), dropped to rank 2 (Sight and Sound) and rank 3
(Cinematography), and fell out of the top 6 for "What is continuity editing?". The failure: the model listed ids up to
50 for 20 candidates, the output was cut and the JSON was invalid, so the vector order was kept.

### Run 2 – same configuration, repeated
| Metric | Vector search only | After reranking |
|---|---|---|
| MRR@6 | **1.000** | 0.900 |
| recall@6 | **1.000** | 1.000 |
| average added latency | – | 3.3 s per question |
| reranker failures | – | 0 / 15 |

The expected source dropped from rank 1 to rank 2 for Sight and Sound, Cinematography and continuity editing; the
other 12 stayed at rank 1. The two runs differ (the model output is not fully deterministic, even at temperature 0).

## Run 3 – `qwen2.5:14b` as reranker (same golden set)
| Metric | Vector search only | After reranking |
|---|---|---|
| MRR@6 | **1.000** | 0.967 |
| recall@6 | **1.000** | 1.000 |
| average added latency | – | 27.3 s per question |
| reranker failures | – | 0 / 15 |

Only "What is continuity editing?" moved (rank 1 → 2). Better than the 1.5B model, but still no gain over vector
search on this set, and 27 s per question is too slow for interactive use.

### Conclusion (default golden set)
With this golden set the vector search is already at the ceiling (MRR 1.0), so reranking cannot improve it, and the
1.5B model used as a listwise reranker makes it slightly worse. The criterion "measured improvement on the golden
set" is **not met** by this configuration. The fallback works (1 failure, answer still correct).
Next experiments: a stronger reranker model, and a harder golden set where the answer is not the top vector hit
(questions that do not name the film or source).

## Hard golden set (`?set=hard`)

`retrieval-post/src/main/resources/eval/rerank-golden-set-hard.json` – 15 questions that do not name the film or the
source (e.g. "Which science-fiction film features a ship computer called HAL 9000?"). Questions about general topics
accept several sources (the Wikipedia page or the course book *Moving Pictures*). The set was written before any run.

### Run 4 – 2026-12-07, `qwen2.5:14b`
| Metric | Vector search only | After reranking |
|---|---|---|
| MRR@6 | 0.956 | **1.000** |
| recall@6 | 1.000 | 1.000 |
| average added latency | – | 26.4 s per question |
| reranker failures | – | 0 / 15 |

The reranker moved the right source from rank 3 to rank 1 for "Which post-war film movement used non-professional
actors and shot on location among the poor?" and kept rank 1 for the other 14 questions: a measured improvement of
MRR@6 (+0.044), driven by one question, at a high latency cost.

### Run 5 – 2026-12-07, `qwen2.5:1.5b`
| Metric | Vector search only | After reranking |
|---|---|---|
| MRR@6 | **0.956** | 0.906 |
| recall@6 | 1.000 | 1.000 |
| average added latency | – | 3.6 s per question |
| reranker failures (fallback to vector order) | – | 3 / 15 |

The 1.5B model made the neorealism question worse (rank 3 → 4), moved the AFI question from rank 1 to 3, and three
times produced a repeating id list until the output was cut (invalid JSON → vector order kept).

## Summary

| Golden set | Reranker | MRR@6 vector → reranked | recall@6 | added latency | failures |
|---|---|---|---|---|---|
| default | qwen2.5:1.5b (run 1) | 1.000 → 0.856 | 1.000 → 0.933 | 3.4 s | 1 |
| default | qwen2.5:1.5b (run 2) | 1.000 → 0.900 | 1.000 → 1.000 | 3.3 s | 0 |
| default | qwen2.5:14b | 1.000 → 0.967 | 1.000 → 1.000 | 27.3 s | 0 |
| hard | qwen2.5:14b | 0.956 → **1.000** | 1.000 → 1.000 | 26.4 s | 0 |
| hard | qwen2.5:1.5b | 0.956 → 0.906 | 1.000 → 1.000 | 3.6 s | 3 |

Only `qwen2.5:14b` on the hard set shows a measured improvement (MRR@6 +0.044, one question moved from rank 3 to 1);
it costs about 26 s per question. The 1.5B model is fast but does not improve the ranking. The vector search with
`nomic-embed-text` is already strong on this corpus (MRR@6 ≥ 0.956 on both sets).

## Decision

The default reranker stays `qwen2.5:1.5b` to keep answers interactive (~3.5 s added). For the configuration that shows
a measured improvement (MRR@6 0.956 → 1.000 on the hard set), run `retrieval-post` with
`APP_RERANKER_MODEL=qwen2.5:14b` (~26 s added per question). Reproduce any run with
`curl -s -X POST "http://localhost:8080/retrieval-post/api/eval/rerank?set=hard"`.
