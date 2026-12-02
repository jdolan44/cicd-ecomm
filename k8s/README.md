# Kubernetes deployment

These manifests deploy the user, order, and inventory services with separate
PostgreSQL databases to the local Kind cluster. The API images are pulled from
the GitLab Container Registry.

From the repository root, copy `.env.example` to `.env` and replace its
placeholder values. Create the cluster, database Secret, and registry pull
Secret. Use a GitLab deploy token with `read_registry` permission, and set
`GITLAB_REGISTRY_USER` and `GITLAB_REGISTRY_PASSWORD` in your shell:

```bash
kind create cluster --config k8s/kind-cluster.yaml
kubectl create secret generic ecommerce-db --from-env-file=.env
kubectl create secret docker-registry gitlab-registry \
  --docker-server=registry.gitlab.com \
  --docker-username="$GITLAB_REGISTRY_USER" \
  --docker-password="$GITLAB_REGISTRY_PASSWORD"
```

Apply the deployments and wait for the workloads:

```bash
kubectl apply -f k8s/user-service/ -f k8s/order-service/ -f k8s/inventory-service/
kubectl rollout status statefulset/user-db
kubectl rollout status statefulset/order-db
kubectl rollout status statefulset/inventory-db
kubectl rollout status deployment/user-api
kubectl rollout status deployment/inventory-api
kubectl rollout status deployment/order-api
```

Services are ClusterIP-only. Forward a local port to access an API; for
example:

```bash
kubectl port-forward service/user-api 8081:8080
kubectl port-forward service/order-api 8082:8080
kubectl port-forward service/inventory-api 8083:8080
```

User and inventory gRPC endpoints are available inside the cluster on port
`9090`. The order service is configured to reach them using Kubernetes
service DNS.
