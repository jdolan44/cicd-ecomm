# order-service
### *Owner: J.W. Coddington*
## What works so far

| Method | Path | Result |
| --- | --- | --- |
| POST | `/api/orders` | Saves a `PENDING` order with its items; `201` + `Location` |
| GET | `/api/orders/{id}` | One order, `404` if unknown |
| GET | `/api/orders?status=PENDING` | Orders in that status; without `status`, all orders |

```json
{ "userId": "3f2b8c1e-5d4a-4e6f-9a7b-0c1d2e3f4a5b",
  "items": [ { "productId": "9a1c7e42-6b3d-4f58-8e2a-7d5c4b3a2f10", "quantity": 2, "unitPriceCents": 1500 } ] }
```

Order, user and product IDs are UUIDs; the order ID is generated here. Money is
an integer number of cents. Nothing is checked against user-service or
inventory-service yet, and no events are published or consumed yet.

## Run Independently

```powershell
Copy-Item .env.example .env      # once, then set POSTGRES_PASSWORD in .env
```

The same file configures both the service and its own Postgres container:

```powershell
docker run -d --name orderdb --env-file .env -p 5433:5432 postgres:15-alpine
mvn spring-boot:run
```

The `5433` in `-p` must match `POSTGRES_PORT` in `.env`; it keeps this database
clear of the catalog one on 5432. The service listens on http://localhost:8080
(set `SERVER_PORT` to move it). Postgres only reads the name, user and password
the first time the container starts, so after changing them run
`docker rm -f orderdb` and start it again.

## Run Compose
...

## Tests

```powershell
mvn test "-Dtest=!*IntegrationTest" "-Dsurefire.failIfNoSpecifiedTests=false"   # unit tests + coverage check
mvn test "-Dtest=*IntegrationTest" "-Djacoco.skip=true"                         # needs Docker (Testcontainers)
mvn test-compile org.pitest:pitest-maven:mutationCoverage                       # mutation tests
```
