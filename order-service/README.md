# order-service
### *Owner: J.W. Coddington*
### **NOTE**: Prompted and provided for your convenience, i.e. my methods are too esoteric
## What works so far

| Method | Path | Result |
| --- | --- | --- |
| POST | `/api/v1/orders` | Checks the user and products over gRPC, copies prices from inventory, saves a `PENDING` order; `201` + `Location` |
| GET | `/api/v1/orders/{id}` | One order, `404` if unknown |
| GET | `/api/v1/orders?status=PENDING` | Orders in that status; without `status`, all orders |

```json
{ "userId": 7,
  "items": [ { "productId": 42, "quantity": 2 } ] }
```

User and product IDs are numbers, as in `contracts/proto`; the order ID is a
UUID generated here. Money is an integer number of cents. The unit price of
each item is copied from inventory-service when the order is placed; a
`unitPriceCents` sent by the client is ignored.

### What POST /api/v1/orders checks

Before saving, the service calls `UserService.GetUser` (user-service) and
`ProductService.GetProduct` (inventory-service) once per distinct product.
Every call has a deadline (`GRPC_DEADLINE`, 2s by default).

| Situation | Answer |
| --- | --- |
| Invalid body (missing or non-positive IDs, quantity < 1) | `400`, nothing called |
| Unknown user | `422`, `"reason": "USER_NOT_FOUND"` |
| User not active | `422`, `"reason": "USER_DEACTIVATED"` |
| Unknown product | `422`, `"reason": "PRODUCT_NOT_FOUND"` |
| Discontinued product | `422`, `"reason": "PRODUCT_DISCONTINUED"` |
| Product without a price | `422`, `"reason": "PRODUCT_HAS_NO_PRICE"` |
| user-service or inventory-service down, failing or slower than the deadline | `503`, `"dependency": "user-service"` (or `inventory-service`) |

Nothing is saved unless every check passes. No events are published or
consumed yet.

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

POST /api/v1/orders needs user-service and inventory-service reachable over gRPC.
`USER_GRPC_TARGET` and `INVENTORY_GRPC_TARGET` in `.env` default to the ports
docker-compose publishes (`static://localhost:9091` and
`static://localhost:9090`). Without them, GETs still work and POST answers
`503`.

The build generates the gRPC stubs from `../contracts/proto`, so run Maven
from this folder inside the full repository. To build the image on its own,
pass that folder as a second build context:

```powershell
docker build --build-context contracts-proto=../contracts/proto -t order-service .
```

## Run Compose
...

## Tests

```powershell
mvn test "-Dtest=!*IntegrationTest" "-Dsurefire.failIfNoSpecifiedTests=false"   # unit tests + coverage check
mvn test "-Dtest=*IntegrationTest" "-Djacoco.skip=true"                         # needs Docker (Testcontainers)
mvn test-compile org.pitest:pitest-maven:mutationCoverage                       # mutation tests
```

The gRPC tests need no other service: `UserClientTest`, `InventoryClientTest`
and `PlaceOrderGrpcWebTest` run against in-process fakes of user-service and
inventory-service (`src/test/.../grpc`), covering success, each rejection, a
failing service and a deadline that expires.
