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

## Ingress on Windows (PowerShell, cloud-provider-kind port-mapping mode)

One Ingress, `k8s/ingress.yaml` (named `ecommerce`), is the single entry point
for the shop. It routes each API prefix to its service, and cloud-provider-kind's
built-in Ingress controller (class `cloud-provider-kind`) serves it:

| Path prefix        | Service         | Port |
|--------------------|-----------------|------|
| `/api/v1/users`    | `user-api`      | 8080 |
| `/api/v1/products` | `inventory-api` | 8080 |
| `/api/v1/orders`   | `order-api`     | 8080 |

Nothing else is routed. gRPC (9090), the `*-db` Services (5432) and
`/actuator/**` stay inside the cluster. Every Service stays `ClusterIP`; these
manifests create no `LoadBalancer` or `NodePort` Service.

Run every command below from the repository root unless it says otherwise.

### 1. Create a GitLab deploy token (one time, in the browser)

You need the Maintainer or Owner role on the project. If you don't have it,
ask whoever owns `team-2-ecomm` to create the token and send it to you
privately.

1. In GitLab, open the project, then **Settings > Repository > Deploy tokens**
   and select **Add token**.
2. **Name:** `kind-registry-pull`. Don't name it `gitlab-deploy-token`,
   because GitLab gives that name special handling and exposes it to CI jobs.
3. **Expiration date:** the end of the semester.
4. **Username:** leave it blank. GitLab generates `gitlab+deploy-token-<n>`.
5. **Scopes:** tick only `read_registry`.
6. Select **Create deploy token**, then copy the username and token. GitLab
   shows the token only once. Keep it in a password manager, never in the repo
   or in `.env`.

### 2. Load the token into this PowerShell session

```powershell
$env:GITLAB_REGISTRY_USER = "gitlab+deploy-token-XXXXXXX"   # the username GitLab showed

# PowerShell 7+ (input is masked):
$env:GITLAB_REGISTRY_PASSWORD = Read-Host "GitLab deploy token" -MaskInput

# Windows PowerShell 5.1 instead:
# $sec = Read-Host "GitLab deploy token" -AsSecureString
# $env:GITLAB_REGISTRY_PASSWORD = [Net.NetworkCredential]::new('', $sec).Password
```

Optional check that the token can pull:

```powershell
$env:GITLAB_REGISTRY_PASSWORD | docker login registry.gitlab.com -u $env:GITLAB_REGISTRY_USER --password-stdin
docker logout registry.gitlab.com
```

### 3. Create the cluster and Secrets

```powershell
kind create cluster --config k8s/kind-cluster.yaml
kubectl create secret generic ecommerce-db --from-env-file=.env
kubectl create secret docker-registry gitlab-registry `
  --docker-server=registry.gitlab.com `
  --docker-username=$env:GITLAB_REGISTRY_USER `
  --docker-password=$env:GITLAB_REGISTRY_PASSWORD

# The cluster keeps its own copy now; clear it from the shell.
Remove-Item Env:GITLAB_REGISTRY_PASSWORD
```

To rotate the token later, run `kubectl delete secret gitlab-registry`, repeat
step 2, recreate the Secret, then run
`kubectl rollout restart deployment/user-api deployment/inventory-api deployment/order-api`.

### 4. Start cloud-provider-kind (separate Administrator PowerShell)

On Windows it must run from a shell opened with **Run as administrator**.
Leave that window open while you work:

```powershell
cloud-provider-kind -enable-lb-port-mapping
```

### 5. Deploy

```powershell
kubectl apply -f k8s/user-service/ -f k8s/order-service/ -f k8s/inventory-service/ -f k8s/ingress.yaml
kubectl rollout status statefulset/user-db
kubectl rollout status statefulset/order-db
kubectl rollout status statefulset/inventory-db
kubectl rollout status deployment/user-api
kubectl rollout status deployment/inventory-api
kubectl rollout status deployment/order-api
kubectl get ingress
kubectl describe ingress ecommerce
```

`kubectl get ingress` should list one Ingress, `ecommerce`, with class
`cloud-provider-kind` and an ADDRESS (a `172.18.x.x` IP). `kubectl describe`
shows its three paths and the backend each one routes to. That IP is on Docker's internal network and can't be reached from
Windows, which is why we use port-mapping mode.

### 6. Find the entry point

In port-mapping mode the gateway's Envoy container publishes port 80 on a
random `localhost` port. Its name starts with `kindccm`:

```powershell
docker ps --filter "name=kindccm" --format "table {{.Names}}\t{{.Ports}}"
```

To store the port in `$port`:

```powershell
$lb   = docker ps --filter "name=kindccm" --format "{{.Names}}" |
        Where-Object { docker port $_ 80/tcp 2>$null } | Select-Object -First 1
$port = ((docker port $lb 80/tcp) | Select-Object -First 1).Split(':')[-1]
"Ingress entry point: http://localhost:$port"
```

The port changes whenever the gateway container is recreated, for example
after restarting cloud-provider-kind or recreating the cluster. Look it up
again when that happens. If the filter finds nothing, run a plain `docker ps`
and find the Envoy container that maps `->80/tcp`.

### 7. Smoke test

Quick check from PowerShell. Use `curl.exe`: in Windows PowerShell 5.1, `curl`
is an alias for `Invoke-WebRequest`.

```powershell
curl.exe -i "http://localhost:$port/api/v1/products"         # 200 + product list
curl.exe -i "http://localhost:$port/api/v1/orders"           # 200 + []
curl.exe -i "http://localhost:$port/actuator/health"         # 404, not routed
```

For the manual order test, open `k8s/smoke-test.http` in VS Code with the
**REST Client** extension (`humao.rest-client`). Set `@baseUrl` to the
reachable Ingress gateway URL (for example, `http://localhost:<port>` in
port-mapping mode). Each request already sends `Host: shop.local`, as required
by the Ingress rule. Send the six requests from top to bottom:

1. List products to select a seeded product (200).
2. Register a user (201).
3. Place an order as the active user (201).
4. Read the created order back (200).
5. Deactivate the user (200).
6. Place another order as that user; order-service rejects it because the
   user is inactive (422).

For report evidence, capture the status line and response body from each
request. The accepted order/readback and rejected order demonstrate the
user-service and inventory-service gRPC checks made by order-service inside
the cluster.

### Verify nothing extra is exposed

```powershell
kubectl get svc        # every TYPE is ClusterIP; no EXTERNAL-IP or NodePort
docker port $lb        # only the gateway's HTTP port; no 9090 and no 5432
```

`kubectl port-forward` (above) still reaches a pod directly, `/actuator`
included. That's a developer tool that uses your kubeconfig credentials, so it
doesn't count as public exposure.
