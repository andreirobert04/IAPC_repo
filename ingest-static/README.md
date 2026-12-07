# ingest-static (Story 1)

Ingests the PDFs from `./resources` into Qdrant (collection `rag_documents`): read page by page, structure-aware
chunking with overlap, embedding with Ollama (`nomic-embed-text`), stored with a stable `doc_id`.
It is the **only** service that creates the Qdrant collection. Port 8083.

| Task | Owner | Status |
|---|---|---|
| Task 1 – PDF ingestion (metadata schema, stable doc_id, no duplicates) | Robert | done |
| Task 2 – Update process (checksum, idempotent re-ingest, atomic replace) | Robert | done |
| Task 3 – Delete process (by doc_id / source, orphan check) | Alin | done |
| Task 4 – Ingestion manifest and re-index | Alin | done |

Only Tasks 1–2 of each story are required for Epic 1; Tasks 3–4 were done as well.

## How it works
- **Startup:** every PDF in `app.rag.pdf.path` is ingested; unchanged files (same SHA-256) are skipped, changed files
  become a new version that replaces the old chunks in one Qdrant batch (upsert + delete), files removed from
  `./resources` are deleted, and orphaned vectors are cleaned up.
- **Chunks written by ingest-dynamic** (`ingest_origin = dynamic`) are never touched by the delete / orphan clean-up.
- **Metadata of every chunk:** `doc_id`, `version`, `source`, `page`, `chunk_index`, `checksum`, `embedding_model`,
  `doc_type`, `ingested_at`.
- **Sample set:** `resources/` includes `access_control_matrix.pdf` (tables) and `security_newsletter_two_columns.pdf`
  (two columns); the default `text` mode reads in content-stream order so columns and table rows are not mixed.

## Endpoints (through the gateway: `http://localhost:8080/ingest-static/...`)
| Method | Path | What it does |
|---|---|---|
| GET | `/api/ingestion/sources` | ingested documents (doc_id, version, checksum, chunks) |
| GET | `/api/ingestion/chunks/sample?n=20&source=` | random chunks with metadata (manual quality check) |
| DELETE | `/api/ingestion/documents/{docId}` | delete all chunks of a document (safe for unknown ids) |
| DELETE | `/api/ingestion/sources/{source}` | delete by file name |
| GET | `/api/ingestion/orphans` | vectors without an active document (should be 0) |
| GET | `/api/ingestion/manifest` / `/api/ingestion/manifest/{docId}` | ingestion manifest and audit log |
| POST | `/api/ingestion/reindex?docId=&source=` | re-index one or all documents with the current embedding model |

## Configuration (`application.yaml`, env variables)
| Property | Env | Default |
|---|---|---|
| `app.rag.chunk.size` / `overlap` / `min-chunk-length` | `APP_CHUNK_SIZE` / `APP_CHUNK_OVERLAP` / `APP_MIN_CHUNK_LENGTH` | 400 / 50 / 20 |
| `app.rag.pdf.mode` | `APP_PDF_MODE` | `text` |
| `app.rag.pdf.path` | `APP_PDF_PATH` | `file:resources/*.pdf` |
| `app.rag.force-rebuild` | `APP_FORCE_REBUILD` | `false` |
| embedding model | `EMBEDDING_MODEL` | `nomic-embed-text:latest` |
| Qdrant | `QDRANT_HOST`, `QDRANT_GRPC_PORT`, `QDRANT_COLLECTION` | localhost, 6334, rag_documents |

No secrets are needed. Logs: one line per file (`NEW` / `UPDATED` / `UNCHANGED` / `FAILED` / `DELETED`) and a summary.

## Tests
`mvn -pl ingest-static test` – `OverlappingTextSplitterTest`, `DocumentIdsTest`, `RagIngestionServiceTest`
(full ingestion, metadata, no duplicates), `RagIngestionUpdateTest` (unchanged skipped, changed replaced with the
expected chunk count, failure keeps the previous version), `RagIngestionDeleteTest` (delete, orphans, dynamic chunks
kept), `RagIngestionManifestTest`.

More detail: root [README](../README.md#static-ingestion-story-1).
