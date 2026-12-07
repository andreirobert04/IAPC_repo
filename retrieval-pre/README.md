# retrieval-pre (Story 3)

Entry point for questions (port 8085): normalizes the query, turns URL parameters into a validated metadata filter
and forwards both to `retrieval-post` through Eureka.

| Task | Owner | Status |
|---|---|---|
| Task 1 – Safe metadata filtering | Alin | done |
| Task 2 – Query normalization | Alin | done |

## Endpoint (through the gateway: `http://localhost:8080/retrieval-pre/api/ask`)
`POST /api/ask` – body: the question as `text/plain`; optional URL parameters = metadata filter.

| Example | Meaning |
|---|---|
| no parameters | standard flow (null filter, latest versions only) |
| `?doc_type=ranking` | one field |
| `?source=a.pdf&page=gte:1&logic=AND` | several fields combined with AND / OR |
| `?filter=(doc_type == 'film' OR doc_type == 'ranking') AND version == 1` | nested expression |
| `?source_type=github-repo&version=1` | explicit older version (Story 2, Task 2) |
| `?unknown_field=x` | **400** with `validFields` and `validOperators` |

**Through the gateway, encode the whole `filter=` value** (e.g. `curl -G --data-urlencode "filter=doc_type IN ['history', 'technique']"`).
If only some characters are encoded (Postman encodes spaces and quotes but not `(`, `)`, `[`, `]`), Spring Cloud Gateway
re-encodes the query when forwarding, `%` becomes `%25`, and the parser answers 400 "Unsupported character '%'".
The Postman collection sends these values fully encoded.

**Whitelisted fields:** `checksum`, `chunk_index`, `doc_id`, `doc_type`, `embedding_model`, `page`, `page_number`,
`source`, `version`, `source_type`, `source_url`, `title`. Raw user strings never reach the vector store: only the
canonical expression built from the validated filter is sent to `retrieval-post`.

**Query normalization:** ordered, precompiled, idempotent, ReDoS-safe rules (whitespace, greetings, polite prefixes and
suffixes, trailing question marks); the original query is logged before normalization.

## Configuration
`SERVER_PORT` (8085), `EUREKA_URL`. `retrieval-post` is resolved through Eureka (LoadBalancerClient). No secrets.
If `retrieval-post` is not registered yet the endpoint answers **503**.

## Tests
`mvn -pl retrieval-pre test` – `MetadataFilterParserTest`, `MetadataFilterSerializerTest`, `AskControllerTest`,
`RetrievalPostClientTest`, `QueryPreprocessorTest` (18-case normalization table, ReDoS time limit, idempotency).

Postman: folder *Story 3 – retrieval-pre* of `postman/IAPC_RAG.postman_collection.json`.
More detail: root [README](../README.md#pre-retrieval-story-3).
