# Shop demo

## Before presenting

Start the local `catalog` Kind cluster and services using the [deployment
guide](deployment-guide.md). Keep cloud-provider-kind running. These examples
assume the seed catalog, trusted local HTTPS certificates, and the `shop-local`
Keycloak client with registration and device login enabled. New customers need
the `user` role. Have a separate shop `admin` account ready for step 5.

Use one **Fish** session for all API calls so the tokens and order IDs stay
available. Use curl 7.82+ and jq. Check that the context is **kind-catalog**
before continuing.

```fish
kubectl config current-context
kubectl -n default get pods
kubectl -n kafka wait kafka/local-kafka --for=condition=Ready --timeout=300s
kubectl -n kafka get kafkatopics,kafkausers
```

Check that all three Kafka users and six topics show **True** and the API pods
are ready. Run this setup in your main Fish session. It uses the Ingress IPv4
address to avoid slow local DNS during the timed outage. HTTPS still verifies
both hostnames.

```fish
set ingressIP (kubectl -n default get ingress ecommerce -o json | jq -er \
    '[.status.loadBalancer.ingress[].ip
        | select(contains(":") | not)][0]')
set demoResolve --resolve "shop.local:443:$ingressIP" --resolve \
    "auth.shop.local:443:$ingressIP"
curl $demoResolve -sS -o /dev/null -w \
    'Orders without a token: %{http_code}\n' https://shop.local/api/v1/orders
set realm https://auth.shop.local/realms/shop-local
curl $demoResolve -fsS "$realm/.well-known/openid-configuration" | jq .issuer
```

Expect **401** for the unauthenticated routing check and
`https://auth.shop.local/realms/shop-local` for the issuer. Stop here if either
check fails.

If [Grafana](http://localhost:3000) already opens, keep the existing
port-forward running and skip this block. Otherwise, run it in a **second
terminal** and leave it running.

```fish
kubectl -n monitoring port-forward svc/promo-stack-grafana 3000:80
```

If you need the password, run the command below in your main terminal. Sign in
to [Grafana](http://localhost:3000) as `admin` before sharing your screen. Keep
the password off screen.

```fish
kubectl -n monitoring get secret promo-stack-grafana -o \
    jsonpath='{.data.admin-password}' | base64 --decode
echo
```

Open **Dashboards → Order Service** and allow a couple of Prometheus scrapes
before placing the first order. If a token expires mid-demo, repeat the device
code and token commands for that account, signing in with the same identity.
Keep the saved IDs and resume with a GET before retrying any submission.

## 1. Register and sign in

### Request a device code

```fish
set oidc https://auth.shop.local/realms/shop-local/protocol/openid-connect

set device (curl $demoResolve -sS "$oidc/auth/device" \
    -d client_id=shop-local \
    -d "scope=openid profile email" | jq -c '.')

echo $device | jq -r '.verification_uri_complete'
```

### Register the customer

Open the printed URL in a **private browser window**. Select **Register**,
create the customer account, and approve the device authorization request.

### Save the access token

Return to the terminal. This stores the token in `$token` without printing it.

```fish
set token (curl $demoResolve -sS "$oidc/token" \
    -d client_id=shop-local \
    -d grant_type=urn:ietf:params:oauth:grant-type:device_code \
    --data-urlencode "device_code="(echo $device | jq -r '.device_code') \
    | jq -er '.access_token // error(.error_description // .error)')
```

### Verify the customer's identity

```fish
curl $demoResolve -sS "$oidc/userinfo" \
    -H "Authorization: Bearer $token" | jq
```

Check that the username and email match the new Keycloak account.

## 2. Create the shop profile

Prepare the profile using the customer's Keycloak details.

```fish
set shop https://shop.local/api/v1

set profile (curl $demoResolve -sS "$oidc/userinfo" \
    -H "Authorization: Bearer $token" \
    | jq -c '{username: .preferred_username, email, displayName: .name}')

echo $profile | jq
```

### Register with the User Service

Submit this request once per customer. If the profile already exists, skip to
verification.

```fish
curl $demoResolve -i "$shop/users" \
    -H "Authorization: Bearer $token" \
    --json "$profile"
```

Expect **201 Created** and a customer record with status `ACTIVE`.

### Verify the shop profile

```fish
curl $demoResolve -sS "$shop/users/me" \
    -H "Authorization: Bearer $token" | jq
```

The User Service identifies the customer from the token. Check that the ID and
username match the registration response.

## 3. Place and confirm an order

Open the **Order Service** dashboard in Grafana and note **Orders placed in the
last hour**. Check the starting stock for the USB-C Charger (product 2).

```fish
curl $demoResolve -fsS "$shop/products/2" \
    -H "Authorization: Bearer $token" | jq
```

Order two chargers. Run this block once. Each successful submission creates a
new order.

```fish
set order (curl $demoResolve -sS "$shop/orders" \
    -H "Authorization: Bearer $token" \
    --json '{"items":[{"productId":2,"quantity":2}]}' | jq -c '.')

echo $order | jq
```

Expect **201 Created**, `PENDING`, and `totalCents: 5998` for a total of $59.98
at $29.99 each. Save the ID for the cancellation demo. If there's no ID, check
your token and existing orders before retrying.

```fish
set orderId (echo $order | jq -er '.id')
and curl $demoResolve -fsS "$shop/orders/$orderId" \
    -H "Authorization: Bearer $token" | jq
```

Repeat the status check until you see `CONFIRMED`. Refresh Grafana after the
next scrape and verify that stock decreased by two (50 → 48 in this run).

```fish
curl $demoResolve -fsS "$shop/products/2" \
    -H "Authorization: Bearer $token" | jq
```

## 4. Order more than the available stock

Order 100 chargers with the same customer token. If 100 or more are available,
increase the quantity above the current stock.

```fish
set rejectedOrder (curl $demoResolve -sS "$shop/orders" \
    -H "Authorization: Bearer $token" \
    --json '{"items":[{"productId":2,"quantity":100}]}' | jq -c '.')

echo $rejectedOrder | jq
```

The order starts as `PENDING`. Repeat only the following check until the status
is `REJECTED` and the rejection reason is `OUT_OF_STOCK`.

```fish
set rejectedOrderId (echo $rejectedOrder | jq -er '.id')
and curl $demoResolve -fsS "$shop/orders/$rejectedOrderId" \
    -H "Authorization: Bearer $token" | jq
```

Verify that stock stayed at the previous count (48 in this run).

```fish
curl $demoResolve -fsS "$shop/products/2" \
    -H "Authorization: Bearer $token" | jq
```

## 5. Race two orders for the last item

Request a new device code for the shop administrator.

```fish
set device (curl $demoResolve -fsS "$oidc/auth/device" \
    -d client_id=shop-local -d "scope=openid profile email" | jq -ec '.')
echo $device | jq -r '.verification_uri_complete'
```

Open the URL in a clean browser session and approve with the shop `admin`
account. Save the token separately so `$token` still belongs to the customer.

```fish
set adminToken (curl $demoResolve -sS "$oidc/token" \
    -d client_id=shop-local \
    -d grant_type=urn:ietf:params:oauth:grant-type:device_code \
    --data-urlencode "device_code="(echo $device | jq -r '.device_code') \
    | jq -er '.access_token // error(.error_description // .error)')
```

Create a fresh product with one unit available.

```fish
set raceProduct (curl $demoResolve -fsS "$shop/products" \
    -H "Authorization: Bearer $adminToken" \
    --json '{"name":"Last Item Demo","category":"ELECTRONICS",
        "description":"Concurrency test product","unitPrice":49.99,
        "stockQuantity":1,"discontinued":false}' | jq -c '.')
echo $raceProduct | jq
set raceProductId (echo $raceProduct | jq -er '.id')
```

Submit two customer orders concurrently. Run this block once per product.

```fish
set raceBody (printf '{"items":[{"productId":%s,"quantity":1}]}' $raceProductId)

set raceOrders (curl $demoResolve -fsS --parallel --parallel-immediate \
    -H "Authorization: Bearer $token" \
    --json "$raceBody" \
    "$shop/orders" "$shop/orders" | jq -esc \
    'if (map(.id) | unique | length) == 2
        then . else error("Check your order list before retrying") end')

echo $raceOrders | jq
```

Check both order IDs and remaining stock. Repeat only this block if either order
is still `PENDING`.

```fish
for id in (echo $raceOrders | jq -r '.[].id')
    curl $demoResolve -fsS "$shop/orders/$id" \
        -H "Authorization: Bearer $token" | jq '{id, status, rejectionReason}'
end

curl $demoResolve -fsS "$shop/products/$raceProductId" \
    -H "Authorization: Bearer $token" | jq '{name, stockQuantity}'
```

Expect one `CONFIRMED`, one `REJECTED` with `OUT_OF_STOCK`, and **0 units
remaining**. Either order can win.

## 6. Verify customer permissions

### Can another customer read the order?

```fish
set device (curl $demoResolve -sS "$oidc/auth/device" \
    -d client_id=shop-local \
    -d "scope=openid profile email" | jq -c '.')
echo $device | jq -r '.verification_uri_complete'
```

Close all private windows and open a fresh private session. Register a second
customer or sign in as a different customer with the `user` role, then approve
the request. Save their token separately.

```fish
set otherToken (curl $demoResolve -sS "$oidc/token" \
    -d client_id=shop-local \
    -d grant_type=urn:ietf:params:oauth:grant-type:device_code \
    --data-urlencode "device_code="(echo $device | jq -r '.device_code') \
    | jq -er '.access_token // error(.error_description // .error)')

curl $demoResolve -fsS "$oidc/userinfo" -H \
    "Authorization: Bearer $otherToken" | jq .preferred_username
```

Confirm the username differs from the original customer's. For a new account,
create its shop profile first so both customers have active accounts. Skip the
POST for an existing profile.

```fish
set otherProfile (curl $demoResolve -fsS "$oidc/userinfo" -H \
    "Authorization: Bearer $otherToken" | jq -ec \
    '{username: .preferred_username, email, displayName: .name}')
curl $demoResolve -i "$shop/users" -H "Authorization: Bearer $otherToken" \
    --json "$otherProfile"
```

```fish
curl $demoResolve -fsS "$shop/users/me" -H \
    "Authorization: Bearer $otherToken" | jq
```

Check for `ACTIVE`. Request the same order from step 3 with each token.

```fish
curl $demoResolve -i "$shop/orders/$orderId" -H "Authorization: Bearer $token"
curl $demoResolve -i "$shop/orders/$orderId" -H \
    "Authorization: Bearer $otherToken"
```

Expect **200 OK** for the owner and **404 Not Found** for the other customer.

### Can a customer change a price?

Use the test product from step 5. Check its price, then try to change it to $1
with the original customer's token.

```fish
set productUrl "$shop/products/$raceProductId"
set product (curl $demoResolve -fsS "$productUrl" -H \
    "Authorization: Bearer $token" | jq -ec '.')
echo $product | jq .unitPrice

set priceChange (echo $product | jq -ec 'del(.id) | .unitPrice = 1')
and curl $demoResolve -i -X PUT "$productUrl" \
    -H "Authorization: Bearer $token" \
    --json "$priceChange"

curl $demoResolve -fsS "$productUrl" -H "Authorization: Bearer $token" | jq \
    .unitPrice
```

Expect **403 Forbidden** and an unchanged price of **$49.99**. A **401** means
authentication failed. Renew the affected token before repeating the check.

## 7. Stop Kafka and watch an order recover

> “Strimzi requires at least one broker and one controller. Our single Kafka pod
> does both jobs, so we can’t scale it to zero. I’ll pause the Kafka process
> instead. That stops message processing while keeping the broker’s data and
> permissions intact.”

Leave the APIs and relay running. If you interrupt the demo during the outage,
run step 5 to resume Kafka.

### 1. Stop Kafka

```fish
kubectl --context kind-catalog -n kafka exec local-kafka-dual-role-0 -- sh -c '
for p in /proc/[0-9]*; do
    if grep -qx java "$p/comm" && grep -aq "kafka.Kafka" "$p/cmdline"; then
        kill -STOP "${p##*/}" && grep "^State:" "$p/status"
        exit $?
    fi
done
echo "Kafka process not found" >&2
exit 1'
```

Look for **T (stopped)**. The pod may still show `Running`.

### 2. Order one charger

Run once. Keep `$orderId` for the cancellation in step 8.

```fish
set outageOrder (curl $demoResolve -fsS --max-time 30 "$shop/orders" \
    -H "Authorization: Bearer $token" \
    --json '{"items":[{"productId":2,"quantity":1}]}' | jq -c '.')
set outageId (echo "$outageOrder" | jq -er '.id // empty')
```

### 3. Show the order is PENDING

```fish
if test -z "$outageId"
    curl $demoResolve -fsS "$shop/orders" -H "Authorization: Bearer $token" | \
    jq 'sort_by(.createdAt) | reverse | .[:3]'
    read -P "Paste the new one-charger order ID: " outageId
end
curl $demoResolve -fsS "$shop/orders/$outageId" -H \
    "Authorization: Bearer $token" | jq '{id, status}'
```

### 4. Show the outbox row

`published_at` is **NULL**. The event is saved and waiting for Kafka.

```fish
function show_outbox --argument-names id
    string match -qr '^[0-9a-fA-F-]{36}$' -- "$id"; or return 1
    printf "%s\n" "SELECT event_id, created_at, published_at
        FROM outbox WHERE message_key = '$id' ORDER BY created_at;" | \
        kubectl --context kind-catalog --request-timeout=4s -n default exec \
    -i order-db-0 -- \
        sh -c 'psql -X -P null=NULL -v ON_ERROR_STOP=1 \
            -U "$POSTGRES_USER" -d "$POSTGRES_DB"'
end

show_outbox "$outageId"
```

### 5. Resume Kafka

```fish
kubectl --context kind-catalog -n kafka exec local-kafka-dual-role-0 -- sh -c '
for p in /proc/[0-9]*; do
    if grep -qx java "$p/comm" && grep -aq "kafka.Kafka" "$p/cmdline"; then
        kill -CONT "${p##*/}" && grep "^State:" "$p/status"
        exit $?
    fi
done
echo "Kafka process not found" >&2
exit 1'
```

The state should no longer be `T (stopped)`. A sleeping JVM (`S`) is normal.

### 6. Show the publication timestamp

Wait a few seconds. Repeat this query until the same `event_id` has a timestamp
in `published_at`.

```fish
show_outbox "$outageId"
```

### 7. Verify the same order is CONFIRMED

If inventory is still processing, repeat only this GET.

```fish
curl $demoResolve -fsS "$shop/orders/$outageId" \
    -H "Authorization: Bearer $token" | jq '{id, status}'
```

## 8. Cancel the original order and show stock returning

Use `$orderId` from step 3, the **two-charger** order. Leave the one-charger
recovery order confirmed. Check the current stock and order before cancelling.

```fish
set beforeCancel (curl $demoResolve -fsS "$shop/products/2" \
    -H "Authorization: Bearer $token" | jq -er .stockQuantity)
echo "Before cancellation: $beforeCancel"
curl $demoResolve -fsS "$shop/orders/$orderId" -H \
    "Authorization: Bearer $token" | jq '{id, status, items}'
```

Verify **CONFIRMED**, then cancel once as the owner.

```fish
curl $demoResolve -i -X POST "$shop/orders/$orderId/cancel" \
    -H "Authorization: Bearer $token"
```

Expect **200 OK** and **CANCELLED**. A **409 Conflict** means the order was
pending or rejected. Inventory releases the reservation asynchronously, so poll
the product until both units return.

```fish
set expected (math "$beforeCancel + 2")
for attempt in (seq 1 15)
    set available (curl $demoResolve -fsS "$shop/products/2" \
        -H "Authorization: Bearer $token" | jq -er .stockQuantity)
    echo "Stock: $available / expected $expected"
    test "$available" = "$expected"; and break
    sleep 2
end
curl $demoResolve -fsS "$shop/orders/$orderId" -H \
    "Authorization: Bearer $token" | jq '{id, status}'
```

You can also show the original order’s placement and cancellation events
together.

```fish
show_outbox "$orderId"
```

Finish by showing **47 → 49** chargers and the saved order marked **CANCELLED**.
The remaining charger is reserved by the recovery order. Refresh **Orders
cancelled in the last hour** in Grafana after the next scrape.
