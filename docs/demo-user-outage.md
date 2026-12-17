# Ordering while the User Service is down

> “Both customers can sign in through Keycloak. Order already knows the first
> customer. For the second, it needs to ask User over gRPC. Let’s see what
> happens when User is offline.”

Use one Fish terminal. Only `user-api` goes offline. Keep Order, Inventory,
Kafka, Keycloak and the Ingress running. If interrupted during the outage, **run
step 7** to restore User.

## 1. Sign in as a known customer

Use an existing customer with an active shop profile from [the main
demo](demo.md). Check that the context is `kind-catalog` and each API has one
ready replica.

```fish
kubectl config current-context
kubectl --context kind-catalog -n default get deploy user-api order-api \
    inventory-api
set shop https://shop.local/api/v1
set oidc https://auth.shop.local/realms/shop-local/protocol/openid-connect
set ingressIP (kubectl --context kind-catalog -n default get ingress \
    ecommerce -o json | jq -er '[.status.loadBalancer.ingress[].ip
        | select(contains(":") | not)][0]')
set demoResolve --resolve "shop.local:443:$ingressIP" --resolve \
    "auth.shop.local:443:$ingressIP"
```

Request a device code.

```fish
set device (curl $demoResolve -fsS "$oidc/auth/device" -d \
    client_id=shop-local -d "scope=openid profile email" | jq -ec '.')
echo $device | jq -r .verification_uri_complete
```

Open the URL in a private window, sign in as the existing customer and approve.
Then save the token.

```fish
set knownToken (curl $demoResolve -sS "$oidc/token" \
    -d client_id=shop-local \
    -d grant_type=urn:ietf:params:oauth:grant-type:device_code \
    --data-urlencode "device_code="(echo $device | jq -r .device_code) \
    | jq -er '.access_token // error(.error_description // .error)')
```

Verify the shop profile and starting stock. Expect `ACTIVE` and at least two
chargers.

```fish
curl $demoResolve -fsS "$shop/users/me" -H \
    "Authorization: Bearer $knownToken" | jq '{id, username, status}'
curl $demoResolve -fsS "$shop/products/2" -H \
    "Authorization: Bearer $knownToken" | jq '{name, stockQuantity}'
```

## 2. Place a first order while User is online

No previous orders are required. Submit once. If Order hasn’t learned about this
customer through Kafka yet, it can look them up over gRPC and save their
identity in `known_users`.

```fish
set body '{"items":[{"productId":2,"quantity":1}]}'
set firstOrder (curl $demoResolve -sS "$shop/orders" \
    -H "Authorization: Bearer $knownToken" --json "$body" | jq -c '.')
echo $firstOrder | jq
set firstOrderId (echo $firstOrder | jq -er '.id // empty')
```

Repeat only this GET until the first order is **CONFIRMED**.

```fish
curl $demoResolve -fsS "$shop/orders/$firstOrderId" \
    -H "Authorization: Bearer $knownToken" | jq '{id, status, items}'
```

### Verify that Order knows this customer

This read-only query matches the Keycloak issuer and subject against the Order
database. Run it again later for the second login.

```fish
function check_known_user --argument-names subject
    string match -qr '^[a-fA-F0-9-]{36}$' -- "$subject"; or return 1
    printf "%s\\n" "SELECT user_id, status FROM known_users
        WHERE issuer = 'https://auth.shop.local/realms/shop-local'
        AND subject = '$subject';" | \
        kubectl --context kind-catalog -n default exec -i order-db-0 -- \
        sh -c 'psql -X -v ON_ERROR_STOP=1 -U "$POSTGRES_USER" -d "$POSTGRES_DB"'
end

set knownSub (curl $demoResolve -fsS "$oidc/userinfo" -H \
    "Authorization: Bearer $knownToken" | jq -er .sub)
check_known_user "$knownSub"
```

Continue only if you see **one ACTIVE row** matching the profile ID from step 1.

## 3. Stop only the User Service

```fish
kubectl --context kind-catalog -n default scale deployment/user-api \
    --current-replicas=1 --replicas=0
kubectl --context kind-catalog -n default wait --for=delete pod -l \
    app=user-api --timeout=90s
kubectl --context kind-catalog -n default get deploy user-api order-api \
    inventory-api
```

Show **0/0** for User and **1/1** for Order and Inventory. Keep User down
through step 6.

## 4. Place an order as the known customer

Submit a second order with the same token and request body. Look for a different
order ID.

```fish
set knownOrder (curl $demoResolve -sS "$shop/orders" \
    -H "Authorization: Bearer $knownToken" --json "$body" | jq -c '.')
echo $knownOrder | jq
set knownOrderId (echo $knownOrder | jq -er '.id // empty')
```

Expect **PENDING**. Repeat only this GET until the same order is **CONFIRMED**.

```fish
curl $demoResolve -fsS "$shop/orders/$knownOrderId" \
    -H "Authorization: Bearer $knownToken" | jq '{id, status, items}'
```

Order found the active customer locally. It could still ask Inventory for the
price and reserve stock through Kafka.

## 5. Sign in as a customer unknown to Order

Close all private windows. Request a fresh code and open the URL in a new
private window.

```fish
set device (curl $demoResolve -fsS "$oidc/auth/device" -d \
    client_id=shop-local -d "scope=openid profile email" | jq -ec '.')
echo $device | jq -r .verification_uri_complete
```

Register a new **Keycloak** account with the usual customer role and approve the
login. **Skip shop profile creation** (`POST /users`). Keycloak is still online.

```fish
set unknownToken (curl $demoResolve -sS "$oidc/token" \
    -d client_id=shop-local \
    -d grant_type=urn:ietf:params:oauth:grant-type:device_code \
    --data-urlencode "device_code="(echo $device | jq -r .device_code) \
    | jq -er '.access_token // error(.error_description // .error)')
```

Show the new username and **zero rows** in Order’s local table.

```fish
set identity (curl $demoResolve -fsS "$oidc/userinfo" -H \
    "Authorization: Bearer $unknownToken" | jq -ec '{preferred_username, sub}')
echo $identity | jq
check_known_user (echo $identity | jq -er .sub)
```

## 6. Try the same order with the second token

```fish
curl $demoResolve -i "$shop/orders" \
    -H "Authorization: Bearer $unknownToken" --json "$body"
```

Expect **503 Service Unavailable** with `"dependency":"user-service"`. Order
tried the gRPC method `GetUserByIdentity` and couldn’t verify this login. No
order was saved. A 401 or 403 means the token or customer role needs checking.

## 7. Restore the User Service

```fish
kubectl --context kind-catalog -n default scale deployment/user-api --replicas=1
kubectl --context kind-catalog -n default rollout status deployment/user-api \
    --timeout=300s
```

## 8. Repeat the unknown customer’s request

```fish
curl $demoResolve -i "$shop/orders" \
    -H "Authorization: Bearer $unknownToken" --json "$body"
```

Expect **422** with `USER_NOT_FOUND`. If gRPC is still reconnecting, wait a few
seconds and retry after a 503. If the token expired, repeat step 5 with the same
Keycloak login.

> “During the outage, Order couldn’t check the second customer. Now User can
> answer and confirms this login has no shop profile.”

## Optional cleanup

Cancel both confirmed orders to return two chargers. Both cancelled orders
remain in the history.

```fish
for id in $firstOrderId $knownOrderId
    curl $demoResolve -fsS -X POST "$shop/orders/$id/cancel" \
        -H "Authorization: Bearer $knownToken" | jq '{id, status}'
end
```

After a few seconds, compare stock with step 1.

```fish
curl $demoResolve -fsS "$shop/products/2" -H \
    "Authorization: Bearer $knownToken" | jq .stockQuantity
```
