# message-service

Persists chat messages for Parley. Consumes messages published by `realtime-gateway`
over Kafka and stores them in Postgres. No WebSocket or HTTP-facing API yet — that
will be added once delivery (pushing stored messages back out to online recipients)
is designed.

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
topic. `MessageIngestListener` here consumes it, maps it onto a `Message`, and
persists it via `MessageRepository`. There's no way yet to push a stored message
back out to an online recipient — that delivery path isn't designed yet.

## Package layout

- `domain` — the `Message` JPA entity.
- `repository` — Spring Data repository for `Message`.
- `kafka` — the inbound message event and the listener that ingests and persists it.
