# IAPC – RAG microservices

Spring Boot 3.3 · Java 21 · Spring AI · Spring Cloud (Eureka + Gateway) · Ollama · Qdrant

**Theme: cinematography.** The assistant answers questions about film history and movements, directors, camera work,
editing and film preservation, only from the ingested documents. The domain is set by the data and the prompt, not by
training the model:
- documents: PDFs in `./resources` (ingest-static) and web pages / remote PDF / repository docs configured in
  `ingest-dynamic` (Wikipedia, National Film Preservation Foundation, OpenTimelineIO), each tagged with a `doc_type`
  (`technique`, `editing`, `history`, `preservation`, `ranking`, `film`);
- system prompt in `retrieval-post`: cinema assistant, answers only from the context, declines other topics;
- chat model `qwen2.5:14b`.

## Architecture

```
client ──► api-gateway :8080 ──(routes by Eureka name)──► retrieval-pre / ingest-static / ingest-dynamic / retrieval-post
                │
                └── eureka-server :8761  (every service registers here)

question flow:  api-gateway ─► retrieval-pre ─(Eureka)─► retrieval-post ─► Qdrant + Ollama ─► answer with citations
ingestion:      ingest-static ─► ./resources/*.pdf ─► Ollama embeddings ─► Qdrant (collection rag_documents)
                ingest-dynamic ─► web pages / remote PDFs / GitHub docs ─► Ollama embeddings ─► same collection (versioned)
```

Each module has its own README: [eureka-server](eureka-server/README.md), [api-gateway](api-gateway/README.md), [ingest-static](ingest-static/README.md), [ingest-dynamic](ingest-dynamic/README.md), [retrieval-pre](retrieval-pre/README.md), [retrieval-post](retrieval-post/README.md). All endpoints: [Postman collection](postman/IAPC_RAG.postman_collection.json).

| Module | Port (local) | Story | What it does |
|---|---|---|---|
| `eureka-server` | 8761 | – | Service registry |
| `api-gateway` | 8080 | – | Spring Cloud Gateway, the only public entry point. Routes `/<service-name>/**` to the service registered in Eureka |
| `ingest-static` | 8083 | Story 1 | Reads the PDFs from `./resources`, chunks, embeds with Ollama, stores in Qdrant. The only service that creates the Qdrant collection |
| `ingest-dynamic` | 8084 | Story 2 | Internet ingestion (web page, remote PDF, repo docs, boilerplate removed) with versioning (`is_latest`, `valid_from`). See [ingest-dynamic/README.md](ingest-dynamic/README.md) |
| `retrieval-pre` | 8085 | Story 3 | Entry point for questions. Safe metadata filtering (Task 1) and query normalization (Task 2), then calls `retrieval-post` through Eureka. Acronym and multi-query expansion go here |
| `retrieval-post` | 8086 | Story 4 | Vector search in Qdrant (latest document versions by default) + grounded answer from Ollama with citations. Reranker, neighbor stitching and evaluation go here |

## Run locally (IntelliJ)

1. Start Qdrant: `docker compose up -d qdrant` (or the old `docker compose -f qdrant.yml up -d` – not both, they use the same ports)
2. Start Ollama and pull the models: `ollama pull qwen2.5:14b` (~9 GB, needs ~16 GB RAM), `ollama pull qwen2.5:1.5b` (reranking), and `ollama pull nomic-embed-text`
3. Run, in this order: `EurekaServerApplication` → `IngestStaticApplication` → `RetrievalPostApplication` → `RetrievalPreApplication` → `ApiGatewayApplication` (`IngestDynamicApplication` is optional)
4. Check http://localhost:8761 – all services should be **UP**

The working directory must be the repo root (IntelliJ default), so `ingest-static` finds `./resources/*.pdf`.

## Run everything with Docker

```bash
cp .env.example .env      # optional, all values have defaults
docker compose up --build -d
```

- Startup order: `qdrant` + `eureka-server` (healthy) → `ingest-static` (creates the collection, first start embeds all PDFs) → `ingest-dynamic`, `retrieval-pre`, `retrieval-post`; `api-gateway` starts after Eureka.
- Only the gateway (8080) is public. Eureka (8761) and Qdrant (6333/6334) are bound to localhost. The services are reachable only through the gateway.
- Ollama runs on the host (for GPU speed); containers reach it at `host.docker.internal:11434`.
- PDFs: put them in `./resources` – the folder is mounted read-only into `ingest-static`. `ingest-dynamic` needs outgoing internet access.

## Try it (through the gateway)

```bash
# ask a question (no filter -> standard flow; polite prefixes & trailing '?' are stripped)
curl -X POST http://localhost:8080/retrieval-pre/api/ask \
  -H "Content-Type: text/plain" \
  -d "Please tell me what the role of a cinematographer is?"

# ask about one topic only (doc_type set in ingest-dynamic)
curl -X POST "http://localhost:8080/retrieval-pre/api/ask?doc_type=history" \
  -H "Content-Type: text/plain" \
  -d "What were the main ideas of the French New Wave?"

# list the ingested documents
curl http://localhost:8080/ingest-static/api/ingestion/sources

# routes the gateway built from Eureka
curl http://localhost:8080/actuator/gateway/routes
```

## Configuration

Each service reads its settings from `application.yaml`; every value can be overridden by an environment variable (see `.env.example`):

| Variable | Default | Used by |
|---|---|---|
| `EUREKA_URL` | `http://localhost:8761/eureka/` | all |
| `QDRANT_HOST` / `QDRANT_GRPC_PORT` / `QDRANT_COLLECTION` | `localhost` / `6334` / `rag_documents` | ingest-static, retrieval-post |
| `OLLAMA_BASE_URL` | `http://localhost:11434` | ingest-static, retrieval-post |
| `CHAT_MODEL` / `EMBEDDING_MODEL` | `qwen2.5:14b` / `nomic-embed-text:latest` | retrieval-post / ingest-static, retrieval-post |
| `CHAT_NUM_CTX` / `CHAT_TEMPERATURE` | `8192` / `0.2` | retrieval-post (Ollama context window and sampling temperature) |
| `APP_PDF_PATH` | `file:resources/*.pdf` | ingest-static |
| `APP_FORCE_REBUILD` | `false` (unchanged files are skipped) | ingest-static |
| `APP_CHUNK_SIZE` / `APP_CHUNK_OVERLAP` | `400` / `50` (tokens) | ingest-static |
| `APP_MIN_CHUNK_LENGTH` | `20` (characters) | ingest-static |
| `APP_PDF_MODE` | `text` (`text` \| `page` \| `paragraph`) | ingest-static |
| `APP_RETRIEVAL_TOP_N` / `APP_RETRIEVAL_TOP_K` | `20` / `6` | retrieval-post (vector candidates / final reranked results) |
| `APP_RERANKER_MODEL` | `qwen2.5:1.5b` | retrieval-post (Ollama model used to rerank candidates) |
| `APP_RERANKER_NUM_CTX` | `16384` | retrieval-post (context window of the reranker call: all top-N candidates are sent in one prompt) |
| `APP_STITCH_TOKEN_BUDGET` | `2500` | retrieval-post (cl100k context tokens, including source citations) |
| `APP_SIMILARITY_THRESHOLD` | `0.0` | retrieval-post |

No secrets are needed for now; `.env` is git-ignored.

## Static ingestion (Story 1)

### Task 1 – PDF ingestion

Every PDF in `./resources` is read page by page, split into chunks and stored in Qdrant.

**Reading** (`app.rag.pdf.mode`)
- `text` (default): content-stream order with PDFBox. Multi-column pages keep each column together and table rows stay on one line.
- `page`: Spring AI `PagePdfDocumentReader` (keeps the visual layout, so columns on the same line get mixed).
- `paragraph`: Spring AI `ParagraphPdfDocumentReader` (only for PDFs with bookmarks).

**Chunking** (`OverlappingTextSplitter`, structure-aware)
- The text is cut into lines and sentences, so a chunk never ends inside a word. A line without punctuation is split on word boundaries.
- At most `APP_CHUNK_SIZE` tokens per chunk; each chunk starts with the last `APP_CHUNK_OVERLAP` tokens of the previous one.
- Chunks shorter than `APP_MIN_CHUNK_LENGTH` characters are dropped.
- Changing the chunk size, the overlap or `EMBEDDING_MODEL` requires re-ingesting (delete the collection and restart `ingest-static`).

**Metadata schema of every chunk**

| Field | Meaning |
|---|---|
| `doc_id` | stable UUID derived from the file name (same for every version of the file) |
| `version` | document version (`1` for now; increased by the update process) |
| `source` | file name |
| `page` | page number (1-based) |
| `chunk_index` | position of the chunk in the whole document, from 0 |
| `checksum` | SHA-256 of the file |
| `embedding_model` | model used for the embedding |
| `ingested_at` | ISO-8601 timestamp of when the chunk was ingested |

**No duplicates:** the Qdrant point id is a UUID derived from `doc_id + version + chunk_index`, so ingesting the same file again overwrites the same points.

**Sample set:** `resources/` contains the cinema PDFs plus the two layout samples required by this task: `access_control_matrix.pdf` (tables) and `security_newsletter_two_columns.pdf` (two columns). The other security-policy PDFs are kept in `samples/security/` and are not ingested.

**Manual check** – random chunks with their metadata:
```bash
curl "http://localhost:8083/api/ingestion/chunks/sample?n=20"
curl "http://localhost:8083/api/ingestion/chunks/sample?n=5&source=security_newsletter_two_columns.pdf"
```

**Tests:** `mvn -pl ingest-static test` (splitter, ids, metadata schema, table extraction, error cases).

### Task 2 – Update process

On every start `ingest-static` compares each PDF with what Qdrant already holds for its `doc_id`:

| Situation | Result | What happens |
|---|---|---|
| not stored yet | `NEW` | ingested as `version 1` |
| same checksum | `UNCHANGED` | skipped (no embedding call) |
| different checksum | `UPDATED` | ingested as `version + 1`, old chunks removed |
| any error | `FAILED` | logged; the stored version is left as it was, the other files continue |

The start-up log ends with a summary, e.g. `Ingestion finished for 9 PDF(s): {UPDATED=1, UNCHANGED=8}`.

**How the replacement stays safe** (`QdrantChunkStore.replace`)
1. Reading, chunking and embedding run first, in memory. If any of them fails, Qdrant is not touched.
2. Then a single Qdrant batch request runs two operations in order: upsert the new chunks, then delete every other chunk of the same `doc_id` (old version or extra chunks). The new content is always written before the old one is deleted, so a query never gets an empty result; old and new chunks coexist only for the duration of that one request.

Qdrant has no multi-operation transactions, so this is "atomic" in the sense of one request issued after all failure-prone work is done.

`APP_FORCE_REBUILD=true` re-ingests every file even if unchanged (e.g. after changing `EMBEDDING_MODEL` or the chunk size); the version stays the same.

**Tests:** `RagIngestionUpdateTest` uses two versions of `backup_policy.pdf` (3 pages → 1 page): new file, unchanged file skipped, changed file replaced with the expected chunk count, failure while embedding / while storing keeps the previous version, force rebuild.

### Task 3 – Delete process

When a PDF is removed from `./resources` or explicitly deleted, all its chunks are removed from Qdrant by `doc_id`, with an immediate post-deletion check to ensure no orphaned vectors remain.

| Situation | Result | What happens |
|---|---|---|
| removed from `./resources` | `DELETED` | on startup reconciliation, all chunks of that `doc_id` are deleted; checked for 0 remaining orphans |
| explicit deletion by `doc_id` / source | – | deletes all chunks matching the document and verifies 0 remaining orphans |
| orphaned vectors in collection | – | collection-wide scan finds vectors without active `doc_id` and purges them |

**How the delete process stays safe** (`QdrantChunkStore.delete` and orphan checks)
1. Deletion runs a filtered delete in Qdrant matching `doc_id == docId`.
2. **Orphaned vectors check:** immediately queries/scrolls Qdrant for any points still carrying that `doc_id`. If any lingering chunks remain (`count > 0`), a `RagException` is thrown to alert to an incomplete deletion.
3. **Reconciliation on startup:** `initializeVectorStore` compares stored `doc_id`s in Qdrant with active PDFs in `./resources`. Any document no longer present on disk is deleted (`DELETED` in summary), and any orphaned vectors without valid documents are cleaned up.

**Endpoints:**
```bash
# delete by stable doc_id
curl -X DELETE http://localhost:8080/ingest-static/api/ingestion/documents/<doc_id>

# delete by source file name
curl -X DELETE http://localhost:8080/ingest-static/api/ingestion/sources/backup_policy.pdf

# inspect orphaned vectors across the collection
curl http://localhost:8080/ingest-static/api/ingestion/orphans
```

**Tests:** `RagIngestionDeleteTest` (delete by `doc_id`, delete by source, non-existent doc handling, failure handling, simulated orphan detection and exception, startup reconciliation for removed files, orphaned vectors purge).

### Task 4 – Ingestion manifest and re-index support

Every ingestion, update, re-index, and delete event is tracked in an ingestion manifest log recording **what** was ingested, **when** (ISO-8601 timestamp), and with **which embedding model version**.

| Event | Result | What happens |
|---|---|---|
| initial ingestion | `NEW` | ingested as version 1; recorded in manifest with timestamp and embedding model |
| same checksum & same model | `UNCHANGED` | skipped without calling embedding model; recorded as `UNCHANGED` in history |
| model version changed | `REINDEXED` | detected embedding model mismatch; re-embeds all chunks with new model version without changing document version |
| explicit re-index request | `REINDEXED` | forces re-chunking and re-embedding with current model via API |
| checksum changed | `UPDATED` | new version replaces old chunks; recorded in manifest with incremented version |
| file removed / deleted | `DELETED` | chunks purged; recorded as `DELETED` in manifest history |

**Endpoints:**
```bash
# get full manifest (active documents + chronological audit log)
curl http://localhost:8080/ingest-static/api/ingestion/manifest

# get manifest for a specific document
curl http://localhost:8080/ingest-static/api/ingestion/manifest/<doc_id>

# re-index all documents with current embedding model
curl -X POST http://localhost:8080/ingest-static/api/ingestion/reindex

# re-index a specific document by source name
curl -X POST "http://localhost:8080/ingest-static/api/ingestion/reindex?source=access_control_matrix.pdf"

# re-index a specific document by doc_id
curl -X POST "http://localhost:8080/ingest-static/api/ingestion/reindex?docId=<doc_id>"
```

**Tests:** `RagIngestionManifestTest` (manifest logging on NEW/UNCHANGED/UPDATED/REINDEXED/DELETED, automatic re-index on model version mismatch, explicit re-index by doc_id/source/all, manifest snapshot vs event history, doc-specific manifest lookup).

## Dynamic ingestion (Story 2)

Details, endpoints and configuration: [ingest-dynamic/README.md](ingest-dynamic/README.md).

### Task 1 – Internet ingestion
- One web page, one remote PDF and one third-party repository's docs are configured in `ingest-dynamic` and ingested on startup.
- Web pages: navigation, header, footer, sidebars, cookie / consent banners and scripts are removed before chunking.
- Every chunk stores `source_url`, `source_type` and `fetched_at`.
- A source that fails (DNS, HTTP error, timeout, too large, unreadable) is logged and skipped; the batch continues.

### Task 2 – Versioning
- A changed document is stored as a new version; the old chunks are **kept** with `is_latest=false` and `valid_from` / `valid_to`.
- `retrieval-post` searches only `is_latest != 'false'` by default; a filter with `version` (e.g. `?version=1` on `retrieval-pre`) returns the older content.
- Dynamic chunks carry `ingest_origin=dynamic`, so the `ingest-static` delete and orphan clean-up (Story 1, Task 3) never removes them.

**Tests:** `mvn -pl ingest-dynamic test`, plus `LatestVersionFilterTest` in `retrieval-post`.

## Pre-retrieval (Story 3)

### Task 1 – Safe metadata filtering

URL query parameters arriving at `retrieval-pre` (`POST /api/ask`) are parsed by `MetadataFilterParser` into a validated `MetadataFilter` AST (`FilterCondition` / `FilterGroup`), and only canonical expressions emitted by `MetadataFilterSerializer` from that validated AST are forwarded to `retrieval-post`. **Raw user strings never reach the vector database.**

- **Whitelisted fields (`MetadataFieldRegistry`):**
  - String fields (`==`, `!=`, `IN`, `NIN`): `checksum`, `doc_id`, `doc_type`, `embedding_model`, `source`
  - Integer fields (`==`, `!=`, `>`, `>=`, `<`, `<=`, `IN`, `NIN`): `chunk_index`, `page`, `page_number`, `version`
- **Multi-variable boolean combinators:** `AND`, `OR` (with parentheses support in `filter=...` or `&logic=AND|OR` for individual query parameters).
- **Null filter fallback:** when no filter parameters are provided (or `filter` is blank), `MetadataFilter` is `null` and the request falls through to the standard unfiltered RAG flow.
- **Invalid filters:** non-whitelisted fields, disallowed operators, type mismatches, or malformed syntax return **HTTP 400** with a JSON error listing `validFields` and `validOperators`.

**Examples (through the gateway):**
```bash
# standard flow (null filter)
curl -X POST http://localhost:8080/retrieval-pre/api/ask \
  -H "Content-Type: text/plain" \
  -d "What is the incident policy?"

# multi-variable AND via URL parameters
curl -X POST "http://localhost:8080/retrieval-pre/api/ask?source=policy_incidentmanagement.pdf&page=gte:1&logic=AND" \
  -H "Content-Type: text/plain" \
  -d "What are the escalation steps?"

# multi-variable OR via URL parameters
curl -X POST "http://localhost:8080/retrieval-pre/api/ask?source=access_control_matrix.pdf&source=compliance_responsibilities.pdf&logic=OR" \
  -H "Content-Type: text/plain" \
  -d "Who is responsible for compliance?"

# nested AND/OR expression via filter parameter
curl -X POST "http://localhost:8080/retrieval-pre/api/ask" \
  --data-urlencode "filter=(doc_type == 'secure_development' OR doc_type == 'policy_incidentmanagement') AND version == 1" \
  -H "Content-Type: text/plain" \
  -d "Summarize the security rules"

# invalid field -> 400 Bad Request listing validFields
curl -i -X POST "http://localhost:8080/retrieval-pre/api/ask?unknown_field=abc" \
  -H "Content-Type: text/plain" \
  -d "What is the incident policy?"
```

**Postman collection:** [`postman/IAPC_RAG.postman_collection.json`](postman/IAPC_RAG.postman_collection.json) (import it in Postman) – folder *Story 3* demonstrates the standard fallback (null filter), single and multi-variable `AND`/`OR` filters, nested expressions, `IN`, and the `400` validation responses; the other folders cover every endpoint of the project.

### Task 2 – Query normalization

`QueryPreprocessor` applies an ordered, precompiled, idempotent, ReDoS-safe rule pipeline while logging the raw original query before transformation:

1. `collapse-whitespace` – collapses whitespace runs (`\s++`) and trims outer spaces.
2. `strip-greeting-prefix` – strips leading greetings (`hi`, `hello`, `hey`, `good morning/afternoon/evening`, `dear assistant`, `excuse me`).
3. `strip-polite-prefix` – strips polite openers (`please`, `kindly`, `could/can/would/will you [please]`, `i would like to know`, `tell me`, etc.) using linear region-advancing `Matcher.lookingAt()`.
4. `strip-polite-suffix` – strips trailing polite closings (`, please`, `, thank you`, `, thanks`).
5. `strip-trailing-question-marks` – strips trailing `?` characters and surrounding spaces.

All regex `Pattern` instances are `static final` (precompiled) with possessive quantifiers / atomic groups and linear tail/region bounds so adversarial inputs execute in $O(n)$ time without catastrophic backtracking.

**Tests:** `mvn -pl retrieval-pre test`
- `MetadataFilterParserTest`, `MetadataFilterSerializerTest`, `AskControllerTest`, `RetrievalPostClientTest`
- `QueryPreprocessorTest` (rule ordering & precompilation, 18-case parameterized normalization table, idempotency, adversarial ReDoS time-limit test, original-query log preservation).

## Post-retrieval and grounding (Story 4)

### Task 1 – Reranking

`retrieval-post` requests `APP_RETRIEVAL_TOP_N` candidates (20 by default), sends them in one batch to the configured Ollama model, then retains the configured `APP_RETRIEVAL_TOP_K` (6 by default). The default model is `qwen2.5:1.5b`, prompted to return candidate IDs in relevance order. Pull it with `ollama pull qwen2.5:1.5b`. (`qwen3:0.6b` was tried first: qwen3 models think by default, Spring AI 1.0.0-M6 cannot disable it, and the answer came back empty.) `APP_RERANKER_MODEL` selects the Ollama model tag. The call uses a 16k context window (`APP_RERANKER_NUM_CTX`) so that all candidates fit (Ollama's default window cut the prompt and the model returned an incomplete ranking). A `<think>` block or text around the JSON in the answer is ignored. The model is asked for the ids of the top-K candidates only (a small model does not reliably list all 20): ranked candidates come first, the others keep their vector-search order; an empty ranking or duplicate/unknown ids still fall back to the vector-search order.

The model is asked for a JSON ordering of the top-K candidate IDs; a partial ranking is completed with the remaining candidates in vector-search order, while empty or malformed rankings (duplicate / unknown ids) are rejected. Any model/response error is logged and preserves the original vector-search order. Each request logs `latency_ms` for this additional Ollama inference. Actual added latency depends on hardware and model loading.

The current three-query golden-set test uses a **hard-coded expected ordering**, not output from the configured model. Its MRR change (`0.61` to `1.00`) only verifies the metric calculation and ranking path; it does not demonstrate that the model improves retrieval quality. Live latency, first measurement (MacBook, Apple silicon, 24 GB, model already loaded): `qwen2.5:1.5b`, 20 candidates → ~4.3 s added per question (`Reranker model=qwen2.5:1.5b input=20 latency_ms=4250`). Live ranking quality is measured with `POST /retrieval-post/api/eval/rerank`: a 15-question cinema golden set (`retrieval-post/src/main/resources/eval/rerank-golden-set.json`, each question labelled with the source that answers it) is run against the live vector store, and MRR@k / recall@k are reported with and without reranking, plus the average added latency. Reference results: [docs/eval/rerank-baseline.md](docs/eval/rerank-baseline.md). To complete evaluation, compare vector-search rankings and actual model rankings on a fixed labeled query set.

### Task 2 – Neighbor stitching

After reranking, chunks with consecutive `chunk_index` values are joined in document order only when `doc_id`, `version`, and `source` match. Exact suffix/prefix overlap is removed. Missing metadata, gaps, and document/version boundaries prevent stitching. The resulting context is capped at `APP_STITCH_TOKEN_BUDGET` cl100k tokens, including source/page citations; the final chunk is truncated if needed.

**Tests:** `mvn -pl retrieval-post test` covers the synthetic golden-set MRR calculation, reranker fallback and model-tag selection, first/last/single-chunk stitching, overlap removal, document boundaries, and context token budget. The reranker tests mock model responses; they do not require Ollama or validate live ranking quality.

## Known limitations / next tasks

- Scope: only Tasks 1–2 of each story are required for this project (Story 2 watcher/webhook and security, Story 3 Tasks 3–4 etc. are out of scope).
- Story 4: the reranker golden set has 15 questions; a full evaluation harness (Task 4: 30+ questions, faithfulness, regression run before merge) is out of scope.
- `retrieval-pre` acronym expansion and multi-query expansion (Story 3, Tasks 3–4) are not added yet.
- Nginx in front of the gateway and JWT authentication (from the project description) are not part of Epic 1.
- Stack differences from the course template: Qdrant instead of PostgreSQL + pgvector, Spring Boot 3.3 + Spring AI 1.0.0-M6 instead of Boot 4 + Spring AI 2.0.
