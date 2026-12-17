# Ecommerce Microservices

Customers can browse products, register a shop profile, place orders, and
cancel confirmed orders. Each service owns its PostgreSQL database.

## Services

| API | Base path | Responsibilities |
| --- | --- | --- |
| [User](user-service/README.md) | `/api/v1/users` | Profiles and deactivation |
| [Inventory](inventory-service/README.md) | `/api/v1/products` | Stock and prices |
| [Order](order-service/README.md) | `/api/v1/orders` | Orders and cancellation |

## Run locally

1. Follow the [deployment guide](docs/deployment-guide.md) to create the Kind
   cluster, configure HTTPS and Keycloak, and start the services.
2. Open the [product catalog](https://shop.local/api/v1/products) to verify
   HTTPS access without signing in.
3. Run the [shop API demo](docs/demo.md) in Fish with curl 7.82+ and jq.
   Register a customer, place an order, and verify that stock changes.

For a fresh cluster, have database credentials, registry pull access, and TLS
certificates ready. The demo also needs the `shop-local` Keycloak realm,
a public client, and customer and administrator accounts.

## How an order works

1. The client sends a Keycloak access token and product quantities to the
   Order REST API over HTTPS. Order checks its local `known_users` table.
   If the customer is missing, Order calls User over gRPC.
2. Order looks up products and prices through Inventory over gRPC. Both
   internal calls use mutual TLS.
3. Order saves a `PENDING` order and publishes `OrderPlaced` through Kafka.
   Inventory tries to reserve stock and publishes the result. Order then
   updates the status to `CONFIRMED` or `REJECTED`.
4. Cancelling a confirmed order publishes `OrderCancelled`. Inventory
   releases the reserved stock and publishes `InventoryReleased`.

## Technology stack

- Java 17, Spring Boot, Maven, and PostgreSQL
- Keycloak for sign-in and role-based access
- REST, gRPC, and Apache Kafka managed by Strimzi
- Docker, Kubernetes (Kind), cloud-provider-kind, and Helm
- Prometheus for metrics and Grafana for dashboards

## Development and testing

Use JDK 17 and Maven 3.9. Start Docker for the Testcontainers integration
tests. Run these commands from the repository root.

```sh
mvn -f inventory-service/pom.xml test
mvn -f order-service/pom.xml test
mvn -f user-service/pom.xml package -DskipTests
```

The [GitLab pipeline](.gitlab-ci.yml) builds and packages affected services
and publishes container images tagged with the short commit SHA and `latest`.
Inventory and Order have unit, integration, and mutation test jobs. User has
no automated tests yet. Use the [User API checks](user-service/README.md)
to verify a deployment manually.

## Documentation and contracts

- [Deployment guide](docs/deployment-guide.md) covers setup, monitoring,
  image updates, troubleshooting, and shutdown.
- [Shop API demo](docs/demo.md) covers ordering, authorization, Kafka
  recovery, and cancellation.
- [User outage demo](docs/demo-user-outage.md) compares orders from known
  and unknown customers while User is offline.
- [Sprint 1 decisions](docs/sprint-01-ADR.md) explain the initial project
  structure, CI pipeline, and event envelope.
- [gRPC definitions](contracts/proto/) and [Kafka events](contracts/events/)
  describe the messages exchanged between services.

## Authors

Jon Purvis, Joe Dolan, and John William Coddington III
