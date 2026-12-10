# Inventory Service
### *Owner: Joe Dolan*

Run service independently:

```bash
docker run --rm --name inventory-service -p 8080:8080 --env-file .env -e "SPRING_DATASOURCE_URL=jdbc:postgresql://host.docker.internal:5432/${DB_NAME}" inventory-service:local
```

Run the database via the Docker Compose file.

## Monitoring

Scrape `/actuator/prometheus` on the service's HTTP port (8080 by default).
Add [prometheus-rules.yml](prometheus-rules.yml) to Prometheus's `rule_files`
and reload its configuration.

| Signal | Prometheus metric | What it measures |
| --- | --- | --- |
| Latency | `inventory:http_request_duration_seconds:p95_5m` | Estimated p95 product API response time in seconds, grouped by HTTP status. |
| Traffic | `inventory:http_requests_per_second:rate5m` | Completed product API requests per second. |
| Errors | `inventory:http_server_errors_per_second:rate5m` | Product API responses with HTTP 5xx status per second. |
| Saturation | `inventory:db_pool_pending_threads:max` | Highest number of threads waiting for a database connection in any scraped inventory pool. |

`inventory_products_created_total` counts successful additions to the product
catalog. To see how many products were added across replicas over the last hour,
query `sum(increase(inventory_products_created_total{application="inventory-service"}[1h]))`.
