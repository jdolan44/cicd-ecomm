# Deployment guide

Deploy the shop locally on a three-node Kind cluster. Run commands from the
repository root in **Fish**. Steps 1–5 bring up the APIs. Steps 6–7 add
monitoring. Complete step 8 before testing authenticated requests.

## Before you start

- Start Docker and install Kind, kubectl, cloud-provider-kind with Ingress
  support, Helm, jq, and curl. The demo uses curl 7.82 or newer.
- Obtain GitLab registry pull access and the credentials and certificates
  listed below. Keep private files outside the repository.
- These instructions assume the Ingress IP is reachable from your machine
  on port 443. The Keycloak console and Grafana use local ports 8080 and 3000.

## 1. Create the cluster and application Secrets

```fish
kind create cluster --config k8s/kind-cluster.yaml
kubectl config current-context
kubectl get nodes
```

Confirm the context is `kind-catalog` and all three nodes are `Ready`.
The APIs, databases, Keycloak, and Ingress use the `default` namespace.

```fish
kubectl config set-context --current --namespace=default
```

Prepare the following files under a private directory such as
`~/.config/shop-local`. Use one unquoted `KEY=value` per line in each
`.env` file. The manifests reference these Secrets but do not create them.

- `keycloak.env` — PostgreSQL keys `username` and `password`
- `ecommerce.env` — `INVENTORY_DB_NAME`, `INVENTORY_DB_USER`,
  `INVENTORY_DB_PASS`, `ORDER_DB_NAME`, `ORDER_DB_USER`, `ORDER_DB_PASS`,
  `USER_DB_NAME`, `USER_DB_USER`, `USER_DB_PASS`
- `config.json` — Docker registry auth for `registry.gitlab.com` with an
  embedded pull credential. A local credential helper alone won't work inside
  the cluster.
- `https/` — `tls.crt` covering both `shop.local` and `auth.shop.local`, plus
  `tls.key`. Trust the issuing CA in your browser and curl.
- `inventory/`, `order/`, `user/` — Each needs its own `tls.crt`, `tls.key`, and
  the shared `ca.crt` for mutual TLS. Order connects as a client to servers
  named `inventory-api` and `user-api`.

Run once per fresh cluster. Adjust the directory if needed.

```fish
set secrets ~/.config/shop-local
kubectl create secret generic keycloak-db --from-env-file=$secrets/keycloak.env
kubectl create secret generic ecommerce-db \
    --from-env-file=$secrets/ecommerce.env
kubectl create secret generic gitlab-registry \
    --type=kubernetes.io/dockerconfigjson \
    --from-file=.dockerconfigjson=$secrets/config.json
kubectl create secret tls ecommerce-tls --cert=$secrets/https/tls.crt \
    --key=$secrets/https/tls.key
for service in inventory order user
    kubectl create secret generic "$service-grpc-tls" \
        --from-file=$secrets/$service/tls.crt \
        --from-file=$secrets/$service/tls.key \
        --from-file=$secrets/$service/ca.crt
end
kubectl get secrets
```

## 2. Deploy Kafka

Create the Kafka namespace.

```fish
kubectl create namespace kafka
```

Install the Strimzi Kafka Operator. The [Kafka
manifest](../k8s/kafka/kafka-kind.yaml)
requires support for Kafka 4.3.1 and the `kafka.strimzi.io/v1` API. Check
compatibility if the upstream `latest` release changes.

```fish
kubectl apply -f 'https://strimzi.io/install/latest?namespace=kafka' -n kafka
```

Wait for the operator to become ready.

```fish
kubectl rollout status deployment/strimzi-cluster-operator -n kafka
```

Deploy the Kafka cluster.

```fish
kubectl apply -f k8s/kafka/kafka-kind.yaml
```

Wait for the Kafka cluster to become ready. This may take a few minutes.

```fish
kubectl wait kafka/local-kafka -n kafka --for=condition=Ready --timeout=300s
```

Create the Kafka topics and users.

```fish
kubectl apply -f k8s/kafka/kafka-topics.yaml
kubectl apply -f k8s/kafka/kafka-users.yaml
```

Wait for all six topics (including three dead-letter topics) and three users.

```fish
kubectl wait -n kafka kafkatopics --all --for=condition=Ready --timeout=300s
kubectl wait -n kafka kafkausers --all --for=condition=Ready --timeout=300s
kubectl get kafka,kafkatopics,kafkausers -n kafka
```

### Make Kafka credentials available to the APIs

Strimzi creates Secrets in `kafka`. The APIs mount them in `default`.
Order expects a different Secret name, and User reads the CA certificate
from a ConfigMap. Copy only the required data, leaving ownership with
Strimzi in the original namespace.

```fish
for source in inventory-service order-service user-service \
    local-kafka-cluster-ca-cert
    set target $source
    if test "$source" = order-service
        set target order-service-kafka-user
    end
    kubectl get secret -n kafka $source -o json |
        jq --arg name "$target" '{apiVersion:"v1",kind:"Secret",
            metadata:{name:$name},type:"Opaque",data:.data}' |
        kubectl apply -n default -f -
end

kubectl get secret -n kafka local-kafka-cluster-ca-cert -o json |
    jq -e '{apiVersion:"v1",kind:"ConfigMap",
            metadata:{name:"kafka-cluster-ca"},
            data:{"ca.crt":(.data["ca.crt"] | @base64d)}}' |
    kubectl apply -n default -f -
kubectl get secrets,configmaps -n default
```

Repeat this block after Kafka certificate rotation and restart the affected
APIs.

## 3. Deploy Keycloak

Deploy the Keycloak PostgreSQL database.

```fish
kubectl apply -f k8s/keycloak/keycloak-db.yaml
```

Wait for the database to become ready.

```fish
kubectl rollout status statefulset/keycloak-db
```

Deploy Keycloak.

```fish
kubectl apply -f k8s/keycloak/keycloak-deployment.yaml
```

Wait for Keycloak to become ready.

```fish
kubectl rollout status deployment/keycloak
```

Check that both Keycloak pods show `1/1` under `READY`.

```fish
kubectl get pods | grep keycloak
```

## 4. Deploy the microservices

Start the three PostgreSQL databases before their APIs.

```fish
for service in inventory order user
    kubectl apply -f "k8s/$service-service/$service-db.yaml"
end
kubectl rollout status statefulset/inventory-db
kubectl rollout status statefulset/order-db
kubectl rollout status statefulset/user-db
```

Deploy the APIs.

```fish
for service in inventory user order
    kubectl apply -f "k8s/$service-service/$service-api.yaml"
end
```

Wait for the APIs to become ready.

```fish
kubectl rollout status deployment/inventory-api
kubectl rollout status deployment/order-api
kubectl rollout status deployment/user-api
```

Check for eight ready pods in `default` (four databases, Keycloak, and three
APIs).

```fish
kubectl get pods
kubectl get events --sort-by=.metadata.creationTimestamp
```

For `FailedMount` or `CreateContainerConfigError`, compare the missing
Secret, key, or ConfigMap in the events with steps 1–2. For `ImagePullBackOff`,
check the image tag and the `gitlab-registry` pull credential.

## 5. Configure Ingress

In a separate terminal, start cloud-provider-kind.
Keep this terminal running while using the application.

```fish
sudo cloud-provider-kind
```

In the original terminal, apply the Ingress configuration.

```fish
kubectl apply -f k8s/ingress.yaml
```

Verify that the Ingress has been assigned an address.

```fish
kubectl get ingress
```

Inspect the configured routing rules.

```fish
kubectl describe ingress ecommerce
```

The Ingress provides the following HTTPS routes:

| Host | Path | Service |
| --- | --- | --- |
| shop.local | /api/v1/products | inventory-api |
| shop.local | /api/v1/orders | order-api |
| shop.local | /api/v1/users | user-api |
| auth.shop.local | /realms | keycloak |
| auth.shop.local | /resources | keycloak |

Update the local hosts file using the IP address listed in the
ADDRESS column of the Ingress.

```fish
sudo vim /etc/hosts
```

Add the following entries, replacing `<INGRESS_IP>` with the
assigned Ingress IP address.

```text
<INGRESS_IP> shop.local
<INGRESS_IP> auth.shop.local
```

Update these entries whenever the Ingress IP changes. Check HTTPS before
continuing. Expect **200** for products and **401** for orders without a token.

```fish
curl -sS -o /dev/null -w 'Products: %{http_code}\n' \
    https://shop.local/api/v1/products
curl -sS -o /dev/null -w 'Orders: %{http_code}\n' \
    https://shop.local/api/v1/orders
```

## 6. Deploy monitoring

Install the Prometheus and Grafana monitoring stack using Helm.

```fish
helm install promo-stack \
    oci://ghcr.io/prometheus-community/charts/kube-prometheus-stack \
    --namespace monitoring \
    --create-namespace \
    --wait
```

Verify that the monitoring pods are running.

```fish
kubectl get pods -n monitoring
```

Deploy the ServiceMonitors and Grafana dashboards for each microservice.

```fish
kubectl apply -f k8s/monitoring/
```

Verify that the ServiceMonitors have been created.

```fish
kubectl get servicemonitors -n monitoring
```

Verify that the Grafana dashboards have been created.

```fish
kubectl get configmaps -n monitoring -l grafana_dashboard=1
```

The following custom dashboards should be present:

- inventory-service-dashboard
- order-service-dashboard
- user-service-dashboard

## 7. Open Grafana in your browser

Start port forwarding in a separate terminal and leave it running while you use
Grafana.

```fish
kubectl port-forward -n monitoring svc/promo-stack-grafana 3000:80
```

In another terminal, run the following command to display the Grafana admin
password.

```fish
kubectl get secret -n monitoring promo-stack-grafana -o \
    jsonpath='{.data.admin-password}' | base64 --decode
echo
```

Open [Grafana](http://localhost:3000) and sign in with the username `admin` and
the password from the terminal.

Select **Dashboards** to find the inventory, order, and user dashboards.

When you're finished, press `Ctrl+C` in the port-forwarding terminal to stop
forwarding.

## 8. Open the Keycloak Admin Console

Keep the HTTPS Ingress running for sign-in. In a separate terminal, forward
the local port configured in `KC_HOSTNAME_ADMIN`.

```fish
kubectl port-forward -n default svc/keycloak 8080:8080
```

Open the [Keycloak Admin Console](http://localhost:8080/admin/master/console/).
On a fresh database, visit [Keycloak locally](http://localhost:8080/) to create
the initial administrator if prompted. The manifest supplies only database
credentials and does not import a realm.

Sign in as the Keycloak administrator. If the shop is not configured yet,
use the console to prepare the [demo](demo.md).

1. Create the `shop-local` realm and enable user registration under **Realm
   settings → Login**.
2. Create the realm roles `user` and `admin`. Add `user` to the default roles
   for new customers.
3. Create a public OpenID Connect client named `shop-local`. Turn off client
   authentication and enable **OAuth 2.0 Device Authorization Grant**.
   Ensure access tokens include realm roles in `realm_access.roles`.
4. Create a separate shop account with the `admin` realm role and a password.
   Keep the Keycloak administrator account separate from the shop accounts.

Check that discovery returns `https://auth.shop.local/realms/shop-local`.

```fish
set realm https://auth.shop.local/realms/shop-local
curl -fsS "$realm/.well-known/openid-configuration" | jq -r .issuer
```

Press `Ctrl+C` in the forwarding terminal when finished. Follow the
[shop API demo](demo.md) to register a customer, place an order, and verify
stock changes.

## Maintenance

### Restart APIs after a code push

Wait for GitLab CI to publish the updated `latest` images. The APIs use
`imagePullPolicy: Always`, so each new pod checks the registry when it starts.
Publishing an image alone leaves existing pods running.

Confirm the current context is `kind-catalog` before making changes.

```fish
kubectl config current-context
```

If only one API changed, restart just that deployment. For example, to update
Order, run the following commands.

```fish
kubectl rollout restart deployment/order-api -n default
kubectl rollout status deployment/order-api -n default --timeout=5m
```

To update all three APIs together, use this block instead.

```fish
kubectl rollout restart deployment/inventory-api deployment/order-api \
    deployment/user-api -n default
kubectl rollout status deployment/inventory-api -n default --timeout=5m
kubectl rollout status deployment/order-api -n default --timeout=5m
kubectl rollout status deployment/user-api -n default --timeout=5m
```

If a Kubernetes manifest also changed, apply the updated file first using the
relevant setup step above.

A change to the deployment's pod template triggers a rollout automatically.

### Check the running images and logs

Compare each running image digest with the corresponding image in the GitLab
registry.
The `latest` tag alone doesn't identify a build.

```fish
set columns 'POD:.metadata.name,READY:.status.containerStatuses[*].ready'
kubectl get pods -n default -l 'app in (inventory-api,order-api,user-api)' \
    -o custom-columns="$columns,IMAGE_ID:.status.containerStatuses[*].imageID"
```

If a rollout fails, check the affected API's recent logs. Replace `order-api` as
needed.

```fish
kubectl logs -n default deployment/order-api --tail=100
```

## Stop the local environment

Press `Ctrl+C` in each terminal running a port forward and in the terminal
running `sudo cloud-provider-kind`. This stops local access. The cluster and
its workloads are still running.

### Stop for the day

If you're using Docker Desktop, quit it to stop the Kind nodes and their
workloads without deleting the cluster. This also stops unrelated local Docker
containers. Kafka uses ephemeral storage, so don't rely on messages surviving a
restart.

To resume, start Docker Desktop and check the existing cluster.

```fish
kubectl --context kind-catalog get nodes
kubectl --context kind-catalog get pods -A
```

Once the nodes are Ready, repeat the local access steps in sections 5 and 7.
Check whether the Ingress address in `/etc/hosts` needs updating.

### Delete the cluster for a fresh start

> **Warning:** Deleting `catalog` removes all workloads, secrets, and database
> data stored inside its Kind nodes. Back up anything you need before
> continuing.

```fish
kind delete cluster --name catalog
kind get clusters
```

Confirm that `catalog` is no longer listed. To rebuild, start at step 1.
