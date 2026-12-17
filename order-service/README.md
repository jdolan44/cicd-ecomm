# Order API

The Keycloak `user` realm role grants access to your own orders.
Send `items` with `productId` and `quantity`. The token identifies the customer.

| Method | Endpoint | Purpose |
| --- | --- | --- |
| POST | `/api/v1/orders` | Place an order |
| GET | `/api/v1/orders` | Filter by `?status=CONFIRMED` |
| GET | `/api/v1/orders/{id}` | Check an order's status |
| POST | `/api/v1/orders/{id}/cancel` | Cancel a confirmed order |

New orders start as `PENDING`. Check again for `CONFIRMED` or `REJECTED`.
Cancellation returns `409 Conflict` for pending or rejected orders.

## Service communication

- **Publishes** `OrderPlaced` and `OrderCancelled` to `order-events`.
- **Subscribes** to `user-events` and uses `UserRegistered` and
  `UserDeactivated` to keep the local `known_users` table up to date.
- **Subscribes** to `inventory-events` for `InventoryReserved`,
  `InventoryReservationFailed`, and `InventoryReleased`.
- **Customer lookup:** When placing an order, Order Service checks `known_users`
  first. Only if the customer's identity is missing does it call [User
  Service](../contracts/proto/user.proto) over gRPC (`GetUserByIdentity`) and
  save the result locally.
- **Product lookup:** Order Service calls [Inventory
  Service](../contracts/proto/inventory.proto) over gRPC to check products and
  prices.

## Testing

Run these commands from `order-service/` with JDK 17 and Maven 3.9.
The first runs a focused unit test. The second runs the full suite and
requires Docker for Testcontainers.

```sh
mvn test -Dtest=OrderLifecycleTest
mvn test
```

See the [shop API demo](../docs/demo.md) to verify the deployed service.
