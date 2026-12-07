# retrieval-post (Story 4)

Retrieval and grounded answer (port 8086): vector search in Qdrant (latest document versions by default), reranking,
neighbor stitching with source headers, then the answer from Ollama (`qwen2.5:14b`) with the cinema-assistant prompt.

| Task | Owner | Status |
|---|---|---|
| Task 1 – Reranker (top-N 20 → top-K 6, fallback to vector order, pinned model, live evaluation) | Alin (fix + evaluation: Robert) | done |
| Task 2 – Neighbor stitching (chunk_index, overlap dedup, token budget, document boundaries) | Alin | done |

## Flow of one question
1. filter = user filter (from retrieval-pre) `AND is_latest != 'false'`, unless the filter names a `version`
   (Story 2, Task 2); parenthesised groups are removed before Qdrant (Spring AI M6 converter ignores them);
2. vector search: top-N = 20 candidates;
3. reranker (`qwen2.5:1.5b`, one Ollama call, 16k context): the model returns the top-K ids; the others keep their
   vector order; on any error the vector order is kept;
4. top-K = 6 chunks → neighbor stitching (same doc_id / version / source, consecutive chunk_index, overlap removed,
   2500-token budget) → context blocks with `[source, page]` headers;
5. answer from the chat model, only from the context; out-of-scope questions are declined.

## Endpoints (through the gateway: `http://localhost:8080/retrieval-post/...`)
| Method | Path | What it does |
|---|---|---|
| POST | `/api/internal-qa/ask?filter=` | answer a question (`text/plain` body); normally called by retrieval-pre |
| POST | `/api/eval/rerank` | **reranker evaluation** on the golden set: MRR@k and recall@k with / without reranking, latency |

## Reranker evaluation (Story 4, Task 1)
Golden set: `src/main/resources/eval/rerank-golden-set.json` – 15 cinema questions, each labelled with the source that
answers it. A retrieved chunk is relevant when its `source` equals that source. Run (with the stack up):
```bash
curl -s -X POST http://localhost:8080/retrieval-post/api/eval/rerank | python3 -m json.tool
```
`?set=hard` runs the harder set `rerank-golden-set-hard.json` (questions that do not name the film or source; some list several acceptable sources, e.g. the Wikipedia page and the course book). Each question and the summary are also logged (`Rerank eval: ...`, `Rerank eval finished: ...`).
Results of all runs: [docs/eval/rerank-baseline.md](../docs/eval/rerank-baseline.md). Summary: the vector search is already strong (MRR@6 ≥ 0.956); `qwen2.5:14b` improves MRR@6 on the hard set (0.956 → 1.000, +~26 s per question), the default `qwen2.5:1.5b` is fast (+~3.5 s) but does not improve the ranking. The default stays `qwen2.5:1.5b`; set `APP_RERANKER_MODEL=qwen2.5:14b` for the better ranking.

## Configuration
| Property | Env | Default |
|---|---|---|
| chat model / context / temperature | `CHAT_MODEL` / `CHAT_NUM_CTX` / `CHAT_TEMPERATURE` | `qwen2.5:14b` / 8192 / 0.2 |
| `app.rag.retrieval-top-n` / `top-k` | `APP_RETRIEVAL_TOP_N` / `APP_RETRIEVAL_TOP_K` | 20 / 6 |
| `app.rag.reranker-model` / `reranker-num-ctx` | `APP_RERANKER_MODEL` / `APP_RERANKER_NUM_CTX` | `qwen2.5:1.5b` / 16384 |
| `app.rag.stitch-token-budget` | `APP_STITCH_TOKEN_BUDGET` | 2500 |
| `app.rag.similarity-threshold` | `APP_SIMILARITY_THRESHOLD` | 0.0 |

Models: `ollama pull qwen2.5:14b qwen2.5:1.5b nomic-embed-text`. No secrets.
Logs: `Reranker model=... input=20 latency_ms=...` (or `failed ... retaining vector-search order`) and
`Retrieved N grounded chunk(s) for filter ...` for every question.

## Tests
`mvn -pl retrieval-post test` – `LatestVersionFilterTest` (two versions: default latest, explicit version),
`OllamaDocumentRerankerTest` (pinned model, context window, partial / malformed / empty rankings, JSON extraction),
`RetrievalPipelineTest` (top-N → top-K, fallback), `NeighborStitcherTest` (first / last / single chunk, overlap,
boundaries, token budget), `RerankEvaluationServiceTest` (metrics, failure counted, golden-set file).

More detail: root [README](../README.md).
