# eureka-server

Service registry (Spring Cloud Netflix Eureka). Every microservice registers here by its `spring.application.name`;
`api-gateway` and `retrieval-pre` use it to find the other services.

| | |
|---|---|
| Port | 8761 (dashboard: http://localhost:8761; bound to localhost in Docker) |
| Registers itself | no (`register-with-eureka: false`) |
| Self-preservation | off (`enable-self-preservation: false`), so a stopped service disappears quickly during development |
| Health | `GET /actuator/health` (used by the docker-compose healthcheck) |

**Configuration:** `SERVER_PORT` (8761), `EUREKA_HOSTNAME` (localhost). No secrets.

**Run:** start it first (`EurekaServerApplication`, or `docker compose up -d eureka-server`); all other services wait for it.
