# Inventory Service
### *Owner: Joe Dolan*

Run service independently:

```bash
docker run --rm --name inventory-service -p 8080:8080 --env-file .env -e "SPRING_DATASOURCE_URL=jdbc:postgresql://host.docker.internal:5432/${DB_NAME}" inventory-service:local
```

Run the database via the Docker Compose file.