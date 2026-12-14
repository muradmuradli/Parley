# message-service

Persists chat messages for Parley. Consumes messages published by `realtime-gateway`
over Kafka, stores them in Postgres, and publishes a delivery event back to Kafka so
`realtime-gateway` can push it straight to the recipient if they're online. Also
serves a small REST API, authenticated the same way as the gateway (a Keycloak JWT),
for a client to fetch its own message history.

## Running it

Start the shared infra first (Postgres, Redis, Kafka, Keycloak):

```bash
cd ../infra
docker compose up -d
```

This service also needs its own Keycloak client secret, for the `message-service`
client's service account (see "User search API" below) - not committed, since it's
a real credential rather than a dev placeholder like the Postgres/Keycloak-admin
passwords elsewhere in this stack. Keycloak generates one automatically the first
time the realm is imported; look it up in its admin console (http://localhost:8080,
`admin`/`admin` → parley realm → Clients → `message-service` → Credentials tab →
Client secret) and export it:

```bash
export KEYCLOAK_ADMIN_CLIENT_SECRET=<value from the Credentials tab>
```

Then run the service:

```bash
./mvnw spring-boot:run
```

It listens on `http://localhost:8082`. Check it's up:

```bash
curl http://localhost:8082/actuator/health
```

## Status

`realtime-gateway` publishes each chat message to the `messages.outbound` Kafka
topic. `MessageIngestListener` here consumes it, maps it onto a `Message`, persists
it via `MessageRepository`, and publishes a `DeliveryEvent` to the
`messages.delivery` topic. `realtime-gateway`'s `DeliveryRouter` consumes that and
routes it to whichever of its instances holds the recipient's socket, if any.

## History API

```bash
curl -H "Authorization: Bearer $TOKEN" http://localhost:8082/api/messages/history
```

Returns every message the caller sent or received, oldest first. The caller is
whoever the bearer token's `sub` claim says it is — there's no id parameter, so
there's no way to request another user's history. See `realtime-gateway`'s README
for how to get a token from Keycloak.

## Conversations API

```bash
curl -H "Authorization: Bearer $TOKEN" http://localhost:8082/api/messages/conversations
```

Returns `[{otherUserId, otherUsername, lastMessage, lastMessageAt, lastMessageFromMe}]`,
one row per person the caller has exchanged messages with, newest conversation
first — the "who have I talked to" list a client renders as a sidebar, next to the
flat `history` endpoint's single timeline. Derived from `history` itself (grouped
by the other party, keeping each group's most recent message) rather than stored
separately; `otherUsername` is resolved the same way the search endpoint resolves
its results, one Keycloak admin lookup per distinct other party in the caller's
history.

## User search API

```bash
curl -H "Authorization: Bearer $TOKEN" "http://localhost:8082/api/users/search?q=test"
```

Returns `[{id, username}]` for users whose username contains `q`, excluding the
caller and disabled/service-account users. There's no users table here — usernames
live in Keycloak, not this service's database — so this proxies the query to
Keycloak's admin API, authenticating as its own `message-service` client
(client-credentials grant, role `view-users`) rather than the caller's token. The
caller still needs a valid session token to use the endpoint; they just don't need
admin rights in Keycloak themselves.

## Package layout

- `domain` — the `Message` JPA entity.
- `repository` — Spring Data repository for `Message`.
- `kafka` — the inbound message event and listener that ingest and persist a
  message, plus the delivery event and publisher that queue it back out for
  `realtime-gateway` to deliver.
- `web` — the history, conversations and user-search endpoints and the views they
  return.
- `keycloak` — `KeycloakUserDirectory`, which talks to Keycloak's admin API on the
  user-search and conversations endpoints' behalf.
- `config` — Spring Security/JWT wiring, mirroring `realtime-gateway`'s.
