# Inventory API

Anyone can browse products. Changes require the Keycloak `admin` realm role.

| Method | Endpoint | Purpose |
| --- | --- | --- |
| GET | `/api/v1/products` | List products |
| GET | `/api/v1/products/{id}` | View a product |
| GET | `/api/v1/products/category/{category}` | List products by category |
| POST | `/api/v1/products` | Create a product |
| PUT | `/api/v1/products/{id}` | Update a product |
| DELETE | `/api/v1/products/{id}` | Delete a product |

## Service communication

- **Publishes** `InventoryReserved`, `InventoryReservationFailed`, and
  `InventoryReleased` to `inventory-events`.
- **Subscribes** to `order-events` for `OrderPlaced` and `OrderCancelled`.
- **[gRPC](../contracts/proto/inventory.proto)** exposes `GetProduct`,
  `UpdateProduct`, and `ListProducts`.

## Testing

Run these commands from `inventory-service/` with JDK 17 and Maven 3.9.
The first runs a focused unit test. The second runs the full suite and
requires Docker for Testcontainers.

```sh
mvn test -Dtest=ProductReservationTest
mvn test
```

See the [shop API demo](../docs/demo.md) to verify the deployed service.
