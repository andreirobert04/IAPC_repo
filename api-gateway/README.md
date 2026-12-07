# api-gateway

Spring Cloud Gateway – the only public entry point (port 8080). Routes are built automatically from Eureka:
`/<service-name>/**` is forwarded to that service (lower-case service ids), e.g.

| Gateway path | Service |
|---|---|
| `/ingest-static/api/ingestion/...` | ingest-static (Story 1) |
| `/ingest-dynamic/api/ingest-dynamic/...` | ingest-dynamic (Story 2) |
| `/retrieval-pre/api/ask` | retrieval-pre (Story 3) – entry point for questions |
| `/retrieval-post/api/...` | retrieval-post (Story 4) |

**Endpoints of its own:** `GET /actuator/health`, `GET /actuator/gateway/routes` (the routes built from Eureka).

**Configuration:** `SERVER_PORT` (8080), `EUREKA_URL` (http://localhost:8761/eureka/). No secrets.

**Note:** every service registered in Eureka is exposed this way, which is fine for the course project; production
would declare explicit routes. JWT authentication and Nginx in front of the gateway are not part of Epic 1.

Postman: all requests of `postman/IAPC_RAG.postman_collection.json` go through this gateway (`{{gateway}}`).
