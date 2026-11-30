# User Service

Spring Boot service for registering, retrieving, and deactivating user profiles.

## Run with Docker

Create the Docker network and database volume:

```bash
docker network create user-service-net
docker volume create user-postgres-data
```

Start PostgreSQL:

```bash
docker run -d \
  --name user-postgres \
  --network user-service-net \
  -e POSTGRES_DB=userdb \
  -e POSTGRES_USER=user \
  -e POSTGRES_PASSWORD=password \
  -p 5433:5432 \
  -v user-postgres-data:/var/lib/postgresql/data \
  postgres:15-alpine
```

Build the image from the repository root so Docker can include the shared
protobuf contract:

```bash
docker build -f user-service/Dockerfile -t user-service:test .
```

Run it on the existing `user-service-net` network:

```bash
docker run --rm \
  --name user-service \
  --network user-service-net \
  --env-file .env \
  -p 8081:8080 \
  -p 9091:9090 \
  user-service:test
```

The HTTP API listens on container port `8080`; the gRPC `UserService` listens
on container port `9090`.

The `.env` file must define:

```env
SPRING_DATASOURCE_URL=jdbc:postgresql://user-postgres:5432/userdb
SPRING_DATASOURCE_USERNAME=user
SPRING_DATASOURCE_PASSWORD=password
```

## Endpoints

```text
POST   /api/v1/users
GET    /api/v1/users/{id}
GET    /api/v1/users/me       (requires X-User-Id)
PATCH  /api/v1/users/{id}/deactivate
```

Use `requests.http` for example requests and validation scenarios.