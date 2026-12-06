# ingest-dynamic (Story 2)

Ingests **internet sources** into the same Qdrant collection as `ingest-static` (`rag_documents`) and keeps
**every version** of a document. Port 8084, registered in Eureka, reachable through the gateway at
`http://localhost:8080/ingest-dynamic/...`.

| Task | Status |
|---|---|
| Task 1 – Internet ingestion (web page, remote PDF, third-party repo docs) | done |
| Task 2 – Versioning (`is_latest`, `valid_from`, query an older version) | done |

Only Tasks 1–2 of each story are in scope for this project.

## Task 1 – Internet ingestion

Sources are configured in `application.yaml` (`app.dynamic.sources`) and ingested **on startup**
(`app.dynamic.run-on-startup`, default `true`) and on demand with `POST /api/ingest-dynamic/run`.

| `type` | Example (default config) | How it is read |
|---|---|---|
| `web-page` | Wikipedia: Cinematography, Film editing, French New Wave, Italian neorealism; rankings (Sight and Sound 2022, AFI 100 Years...100 Movies 2007); films (Citizen Kane, Vertigo, The Godfather, 2001: A Space Odyssey, Tokyo Story, Bicycle Thieves, Casablanca) | HTML downloaded, **boilerplate removed** with jsoup, main content kept as text |
| `remote-pdf` | National Film Preservation Foundation – The Film Preservation Guide, ch. 2 (`fpg_2.pdf`) | PDF downloaded, read page by page in content-stream order (same approach as `ingest-static`) |
| `github-repo` | `AcademySoftwareFoundation/OpenTimelineIO` → `docs/tutorials/otio-timeline-structure.md` | GitHub contents API; `path` can be one file or a folder (up to `max-repo-files` `.md/.txt/.rst/.adoc` files) |

**Boilerplate removal** (`HtmlBoilerplateCleaner`)
- removed tags: `script, style, noscript, iframe, svg, nav, header, footer, aside, form, button, dialog …`
- removed ARIA roles: `navigation, banner, contentinfo, complementary, search, dialog`, hidden elements
- removed by id/class name: `cookie, consent, gdpr, onetrust, cookiebot, banner, nav, menu, breadcrumb, sidebar, footer, newsletter, share, social, ads, popup, modal …`
- if the page has `<main>` / `<article>` / `role=main`, only that part is kept
- one block (heading, paragraph, list item, table row) per line, so the chunker can split on structure
- markdown docs: front matter, badges, images, HTML comments and link targets are removed

**Metadata of every dynamic chunk** (same names as `ingest-static` for the common fields)

| Field | Example |
|---|---|
| `doc_id` | UUID from the source key (URL, or `github:owner/repo/path`) – stable across versions |
| `version` | `1`, `2`, … |
| `source`, `source_url` | the fetched URL |
| `source_type` | `web-page` \| `remote-pdf` \| `github-repo` |
| `doc_type` | topic from the source config (`doc-type`: technique, editing, history, preservation); defaults to the source type |
| `title`, `page`, `chunk_index`, `checksum`, `embedding_model` | |
| `fetched_at` | fetch date (ISO-8601, UTC) |
| `valid_from`, `valid_to`, `is_latest` | versioning (Task 2). `is_latest` is the string `"true"` / `"false"`: Spring AI's Qdrant filter converter (1.0.0-M6) only supports string and number values |
| `ingest_origin` | `dynamic` – `ingest-static`'s delete/orphan clean-up ignores these chunks |

**Failures** – a source that cannot be fetched (DNS error, HTTP 4xx/5xx, timeout, too large, not a PDF, no text left)
is logged with `Source FAILED and skipped: …` and the batch continues with the next source. The run ends with a
summary log line and the JSON report lists the failed source with its error.
Limits: `app.dynamic.fetch.timeout-seconds` (20), `max-bytes` (10 MB), only `http(s)` URLs.

## Task 2 – Versioning

| Situation | Result | What happens |
|---|---|---|
| first fetch | `NEW` | chunks stored as `version 1`, `is_latest=true`, `valid_from=fetched_at` |
| same content again | `UNCHANGED` | same SHA-256 of the cleaned text → nothing is written |
| content changed | `NEW_VERSION` | new chunks stored as `version N+1`, `is_latest=true`; the previous chunks are **kept** and get `is_latest=false`, `valid_to=<new valid_from>` |

Chunk ids are `uuid(doc_id + version + chunk_index)`, so versions never overwrite each other. The new version and the
"retire the old one" update are sent to Qdrant in **one** `batchUpdate` request (upsert first, then set payload).
For repository docs the branch / commit is not part of the identity: ingesting the same file from another `ref`
creates a new version of the same document.

**Querying versions** (in `retrieval-post`, `LatestVersionFilter`)
- default query → filter `is_latest != 'false'` → only the latest version (static chunks have no `is_latest`, so they are still found)
- filter that names a version, e.g. `?version=1` on `retrieval-pre` → that filter is used as is → the older content is returned
- the filter is passed to the retriever as an expression tree with the parenthesised groups removed: Spring AI's Qdrant converter (1.0.0-M6) silently ignores groups, which would drop conditions like `source_type`
- `retrieval-post` logs `Retrieved N chunk(s) for filter ...` for every question

## Endpoints (through the gateway)

```bash
# re-run all configured sources
curl -X POST http://localhost:8080/ingest-dynamic/api/ingest-dynamic/run

# ingest ad-hoc sources (one bad URL to see the "failed source does not stop the batch" behaviour)
curl -X POST http://localhost:8080/ingest-dynamic/api/ingest-dynamic/ingest \
  -H "Content-Type: application/json" \
  -d '[{"type":"web-page","url":"https://cheatsheetseries.owasp.org/cheatsheets/Session_Management_Cheat_Sheet.html"},
       {"type":"web-page","url":"https://does-not-exist.invalid/page"}]'

# versions of one document (key = URL, or github:owner/repo/path)
curl "http://localhost:8080/ingest-dynamic/api/ingest-dynamic/versions?key=github:OWASP/CheatSheetSeries/cheatsheets/Logging_Cheat_Sheet.md"

# demo of a second version: the same repo file from an older commit, then from master
curl -X POST http://localhost:8080/ingest-dynamic/api/ingest-dynamic/ingest -H "Content-Type: application/json" \
  -d '[{"type":"github-repo","repo":"OWASP/CheatSheetSeries","path":"cheatsheets/Logging_Cheat_Sheet.md","ref":"<older commit sha>"}]'

# ask: latest version only (default) vs an explicit older version
curl -X POST "http://localhost:8080/retrieval-pre/api/ask?source_type=github-repo" -H "Content-Type: text/plain" -d "What should be logged?"
curl -X POST "http://localhost:8080/retrieval-pre/api/ask?source_type=github-repo&version=1" -H "Content-Type: text/plain" -d "What should be logged?"
```

## Configuration

| Property | Env variable | Default |
|---|---|---|
| `app.dynamic.run-on-startup` | `APP_DYNAMIC_RUN_ON_STARTUP` | `true` |
| `app.dynamic.chunk.size` / `overlap` / `min-chunk-length` | `APP_CHUNK_SIZE` / `APP_CHUNK_OVERLAP` / `APP_MIN_CHUNK_LENGTH` | `400` / `50` / `20` |
| `app.dynamic.fetch.timeout-seconds` | `APP_FETCH_TIMEOUT_SECONDS` | `20` |
| `app.dynamic.fetch.max-bytes` | `APP_FETCH_MAX_BYTES` | `10485760` |
| `app.dynamic.fetch.max-repo-files` | `APP_FETCH_MAX_REPO_FILES` | `5` |
| `app.dynamic.sources` | – | the three sources above |

Qdrant `initialize-schema` is `false` here: the collection is created by `ingest-static` (docker compose starts
`ingest-dynamic` only after `ingest-static` is healthy). No secrets are needed – the GitHub API is used anonymously
(60 requests/hour).

## Tests

`mvn -pl ingest-dynamic test`
- `DynamicIngestionServiceTest` – web page + remote PDF + repo docs ingested with `source_url` / `fetched_at`;
  one failed source does not stop the batch; unchanged source skipped; two versions of one document: old chunks kept
  with `is_latest=false`, `valid_from`, `valid_to`; default (latest) vs explicit version; repo file from another branch = new version
- `HtmlBoilerplateCleanerTest` – nav, header, footer, sidebar, cookie / consent banners and scripts removed; markdown clean-up
- `HttpDownloaderTest` – non-http URLs and incomplete sources are rejected

Related tests in other modules: `retrieval-post` `LatestVersionFilterTest` (two versions in a vector store, default
query returns the latest, `version == 1` returns the old content) and `ingest-static`
`RagIngestionDeleteTest.staticCleanUpNeverDeletesChunksWrittenByIngestDynamic`.

## Code map

```
config/      DynamicIngestionProperties (app.dynamic.*), DynamicConstants (metadata keys), SourceType
source/      HttpDownloader (timeout + size limit), HttpDocumentFetcher (web / pdf / github), FetchedDocument
extract/     HtmlBoilerplateCleaner, MarkdownCleaner, RemotePdfReader
chunking/    OverlappingTextSplitter, DocumentIds (same as ingest-static)
store/       VersionedChunkStore, QdrantVersionedChunkStore
service/     DynamicIngestionService, StartupIngestionRunner
controller/  DynamicIngestionController
```
