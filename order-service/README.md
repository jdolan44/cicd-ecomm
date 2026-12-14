# order-service
### *Owner: J.W. Coddington*
### **NOTE**: Prompted and provided for your convenience, i.e. my methods are too esoteric
## What works so far

| Method | Path | Result |
| --- | --- | --- |
| POST | `/api/v1/orders` | Checks the user and products over gRPC, copies prices from inventory, saves a `PENDING` order for the caller; `201` + `Location` |
| GET | `/api/v1/orders/{id}` | One of the caller's orders, `404` if unknown or someone else's |
| GET | `/api/v1/orders?status=PENDING` | The caller's orders in that status; without `status`, all of them |
| POST | `/api/v1/orders/{id}/cancel` | Cancels a `CONFIRMED` order and publishes `OrderCancelled`; `200` + the order, `409` if it is `PENDING` or `REJECTED`, `404` if unknown or someone else's |

```json
{ "items": [ { "productId": 42, "quantity": 2 } ] }
```

### Who may call (Keycloak)

Every `/api/v1/orders` request needs a Keycloak access token
(`Authorization: Bearer ...`) from the realm in `KEYCLOAK_ISSUER_URI`, with the
realm role `customer`: no token answers `401`, a token without the role `403`.
`/actuator/health` and `/actuator/prometheus` need none.

The caller is never taken from the request body. The token's `iss` and `sub`
are looked up in `known_users`, which `UserRegistered` fills, to find the
user-service ID; orders are stored and queried by that ID. Another customer's
order is answered exactly like a missing one (`404`), so order IDs reveal
nothing. When a valid token's identity is not in `known_users` yet (its
`UserRegistered` has not arrived), POST asks user-service over gRPC
(`UserService.GetUserByIdentity`) and stores the answer in `known_users`, so
the next order needs no call; if user-service has no such user either, POST
answers `422` `USER_NOT_FOUND`. GET and cancel never call user-service: a login
not in `known_users` simply has no orders. A user that `UserDeactivated` has
already deactivated here is refused without asking user-service.

User and product IDs are numbers, as in `contracts/proto`; the order ID is a
UUID generated here. Money is an integer number of cents. The unit price of
each item is copied from inventory-service when the order is placed; a
`unitPriceCents` sent by the client is ignored.

### What POST /api/v1/orders checks

Before saving, the service checks the user against its own `known_users`
table (a local copy of user-service's users, kept up to date from
`user-events`; user-service is called only for a login not in it), then calls
`ProductService.GetProduct` (inventory-service) once per distinct product.
Every gRPC call has a deadline (`GRPC_DEADLINE`, 2s by default).

| Situation | Answer |
| --- | --- |
| Invalid body (missing or non-positive IDs, quantity < 1) | `400`, nothing called |
| User neither in `known_users` nor in user-service | `422`, `"reason": "USER_NOT_FOUND"` |
| User not in `known_users`, and user-service down, failing or slower than the deadline | `503`, `"dependency": "user-service"` |
| User not active | `422`, `"reason": "USER_DEACTIVATED"` |
| Unknown product | `422`, `"reason": "PRODUCT_NOT_FOUND"` |
| Discontinued product | `422`, `"reason": "PRODUCT_DISCONTINUED"` |
| Product without a price | `422`, `"reason": "PRODUCT_HAS_NO_PRICE"` |
| inventory-service down, failing or slower than the deadline | `503`, `"dependency": "inventory-service"` |

Nothing is saved unless every check passes.

## Events (Kafka)

| Topic | Event | Direction | What order-service does |
| --- | --- | --- | --- |
| `order-events` | `OrderPlaced` | publishes | written when an order is placed |
| `order-events` | `OrderCancelled` | publishes | written when a confirmed order is cancelled |
| `inventory-events` | `InventoryReserved` | consumes | `PENDING` order becomes `CONFIRMED` |
| `inventory-events` | `InventoryReservationFailed` | consumes | `PENDING` order becomes `REJECTED`; `rejectionReason` keeps the reason |
| `inventory-events` | `InventoryReleased` | consumes | recorded; the order is already `CANCELLED` |
| `user-events` | `UserRegistered`, `UserDeactivated` | consumes | keeps the `known_users` table up to date; orders are checked against it. `UserRegistered` must carry the Keycloak `issuer` and `subject` |

Messages are keyed by order ID, so all events of one order stay in order on one
partition. The consumer group is `order-service`.

**Transactional outbox.** The request path never calls Kafka. `OrderService`
saves the order and an `outbox` row (an `OrderEvent` built by
`OrderEventFactory`) in one database transaction, so an order is never saved
without its event or the other way round. A scheduled `OrderEventRelay`
publishes unpublished rows through `EventProducer`, oldest first, every 500 ms
(`OUTBOX_RELAY_INTERVAL`), waits for the broker's acknowledgement, and only then
marks each row published. If a send fails, the batch stops there and is retried
on the next poll; `SELECT ... FOR UPDATE SKIP LOCKED` lets two replicas share the
work. Delivery is therefore at least once, never lost.

**Consumers.** `OrderInventoryConsumer` (inventory-events) and
`OrderUserConsumer` (user-events) read each message with `EventDeserializer`
and hand it to the handler for its `eventType` (`InventoryReservedHandler`,
`UserRegisteredHandler`, ...); other event types are ignored. Handlers are thin:
the work is done by `OrderService` (`confirmOrder`, `rejectOrder`,
`recordInventoryReleased`) and `KnownUserService` (`registerUser`,
`deactivateUser`), the same layout as inventory-service.

**Idempotent consumers.** Each handled event's `eventId` is saved in
`processed_events` in the same transaction as the change it caused, so a
redelivered event changes nothing. Status changes only move forward from
`PENDING` (a late `InventoryReservationFailed` cannot undo a confirmation), and
`orders.version` (optimistic locking) stops a cancellation and an inventory
event from overwriting each other; the loser is retried (consumer) or answered
with `409` (HTTP). A `UserRegistered` never reactivates a user that
`UserDeactivated` has already deactivated.

**Cancelling.** `POST /api/v1/orders/{id}/cancel` moves a `CONFIRMED` order to
`CANCELLED` and writes `OrderCancelled`; inventory-service releases the stock
and answers `InventoryReleased`. Cancelling an already cancelled order answers
`200` again without a second event. A `PENDING` order cannot be cancelled yet
(`409`): its reservation may still be on the way.

**Failures.** A message that is not a valid event is logged and skipped at
once; any other failure is retried three times, a second apart, then logged and
skipped (`OrderKafkaConfiguration`). Dead-letter topics will replace "skipped" later.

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

Events go to the Kafka broker at `KAFKA_BOOTSTRAP_SERVERS` (`localhost:9092` by
default). For a local single-node broker:

```powershell
docker run -d --name kafka -p 9092:9092 apache/kafka:3.9.1
```

Without a broker the service still starts and answers HTTP; outbox rows simply
wait until the broker is reachable.

POST /api/v1/orders needs inventory-service reachable over gRPC, and the user
in `known_users` (registered through `user-events`).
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

The integration tests start Postgres and Kafka (`apache/kafka:3.9.1`) in
containers. `OrderKafkaIntegrationTest` places orders over HTTP and reads
`OrderPlaced`/`OrderCancelled` from `order-events`, and sends inventory and
user events the way the other services do, including duplicates.

The gRPC tests need no other service: `InventoryClientTest` and
`PlaceOrderGrpcWebTest` run against in-process fakes (`src/test/.../grpc`) of
inventory-service, covering success, each rejection, a
failing service and a deadline that expires.

## Kubernetes (Kind + Strimzi)

`k8s/order-service/order-api.yaml` connects to the Strimzi cluster in
`k8s/kafka` over its TLS listener (`local-kafka-kafka-bootstrap.kafka.svc:9093`)
with the `order-service` KafkaUser's certificate. Strimzi writes that
certificate, and the cluster CA the broker's certificate is signed with, to
Secrets in the `kafka` namespace; a Pod can only mount Secrets from its own
namespace, so copy both to `default` once the KafkaUser is ready (and again
after Strimzi renews them):

```powershell
kubectl wait kafkauser/order-service -n kafka --for=condition=Ready --timeout=120s

function Copy-KafkaSecret([string]$name, [string]$copyName) {
  $s = kubectl get secret $name -n kafka -o json | ConvertFrom-Json
  @{ apiVersion = 'v1'; kind = 'Secret'; type = $s.type
     metadata = @{ name = $copyName; namespace = 'default' }
     data = $s.data } | ConvertTo-Json -Depth 5 | kubectl apply -f -
}
Copy-KafkaSecret order-service order-service-kafka-user
Copy-KafkaSecret local-kafka-cluster-ca-cert local-kafka-cluster-ca-cert
```

Then apply `k8s/order-service/` as usual. The `order-service` KafkaUser may
write `order-events`, read `inventory-events` and `user-events`, and read with
the `order-service` group, which is exactly what this service uses. It cannot
create topics: they come from `k8s/kafka/kafka-topics.yaml`.
