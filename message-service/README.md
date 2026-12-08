# message-service

Persists chat messages for Parley. Consumes messages published by `realtime-gateway`
over Kafka, stores them in Postgres, and publishes a delivery event back to Kafka so
`realtime-gateway` can push it straight to the recipient if they're online. No
WebSocket or HTTP-facing API of its own yet — there's still no way for a client to
fetch message history.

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
`messages.delivery` topic. `realtime-gateway`'s `DeliveryListener` consumes that and
pushes it down the recipient's socket if they're connected. There's still no REST
API for a newly opened client to fetch message history.

## Package layout

- `domain` — the `Message` JPA entity.
- `repository` — Spring Data repository for `Message`.
- `kafka` — the inbound message event and listener that ingest and persist a
  message, plus the delivery event and publisher that queue it back out for
  `realtime-gateway` to deliver.
