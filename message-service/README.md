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

## Package layout

- `domain` — the `Message` JPA entity.
- `repository` — Spring Data repository for `Message`.
- `kafka` — the inbound message event and listener that ingest and persist a
  message, plus the delivery event and publisher that queue it back out for
  `realtime-gateway` to deliver.
- `web` — the history endpoint and the view it returns.
- `config` — Spring Security/JWT wiring, mirroring `realtime-gateway`'s.
