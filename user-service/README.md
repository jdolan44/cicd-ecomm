# User API

Sign in through Keycloak, then register a shop profile once per account.
Use `GET /api/v1/users/me` to check whether you already have one.

| Method | Endpoint | Realm role | Purpose |
| --- | --- | --- | --- |
| POST | `/api/v1/users` | `user` | Register your profile |
| GET | `/api/v1/users/me` | `user` | View your profile |
| GET | `/api/v1/users/{id}` | `admin` | Look up a user |
| PATCH | `/api/v1/users/{id}/deactivate` | `admin` | Deactivate a user |

## Service communication

- **Publishes** `UserRegistered` and `UserDeactivated` to `user-events`.
- **Subscribes** to no Kafka topics.
- **[gRPC](../contracts/proto/user.proto)** exposes `GetUser` and
  `GetUserByIdentity`.

## Manual checks

This service has no automated tests yet. From `user-service/`, build the
JAR with JDK 17 and Maven 3.9.

```sh
mvn package -DskipTests
```

After [deployment](../docs/deployment-guide.md), follow the
[shop API demo](../docs/demo.md) to sign in and register a profile.
Call `GET /api/v1/users/me` with the same token and check that the returned
ID matches the registered profile. The [outage demo](../docs/demo-user-outage.md)
also checks how Order handles a failed User lookup and recovery.
