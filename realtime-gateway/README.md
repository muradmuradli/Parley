# realtime-gateway

The WebSocket entry point for Parley. It holds WebSocket connections, authenticates
users against Keycloak at handshake time, tracks which user id is on which socket,
and publishes each chat message to Kafka for `message-service` to persist. It also
consumes delivery events back from Kafka and pushes them down to the recipient's
socket if they're connected to this gateway instance. With more than one instance,
a recipient connected elsewhere won't receive it — that needs routing through
Redis/Kafka and isn't built yet.

## Running it

Start the shared infra first (Postgres, Redis, Kafka, Keycloak):

```bash
cd ../infra
docker compose up -d
```

Then run the gateway:

```bash
./mvnw spring-boot:run
```

It listens on `http://localhost:8081`. Check it's up:

```bash
curl http://localhost:8081/actuator/health
```

## Getting a test token from Keycloak

The `infra` docker-compose brings up Keycloak with a `parley` realm already
provisioned (via realm import), including a public client `gateway-test-client`
(direct access grants enabled, no secret) and a test user `testuser` / `testpass`.

Get a token with the resource owner password grant:

```bash
curl -s -X POST http://localhost:8080/realms/parley/protocol/openid-connect/token \
  -d "client_id=gateway-test-client" \
  -d "grant_type=password" \
  -d "username=testuser" \
  -d "password=testpass" | jq -r .access_token
```

## Connecting to the WebSocket

The handshake expects the token as an `access_token` query parameter, since
browsers cannot set an `Authorization` header on a WebSocket upgrade request (see
the `TODO` in `JwtHandshakeInterceptor`):

```
ws://localhost:8081/ws?access_token=<token>
```

With a token in hand, try it with a CLI WebSocket client, e.g. `websocat`:

```bash
TOKEN=$(curl -s -X POST http://localhost:8080/realms/parley/protocol/openid-connect/token \
  -d "client_id=gateway-test-client" -d "grant_type=password" \
  -d "username=testuser" -d "password=testpass" | jq -r .access_token)

websocat "ws://localhost:8081/ws?access_token=$TOKEN"
```

Send a chat message as JSON — `recipientId` can be any user id, it doesn't need to be
connected:

```json
{"recipientId": "some-other-user-id", "content": "hey"}
```

This gets published to the `messages.outbound` Kafka topic for `message-service` to
pick up and persist. Nothing is echoed back to the sender; a malformed payload gets
back a JSON error instead. Once `message-service` persists the message, it publishes
a delivery event to the `messages.delivery` topic, which gets pushed straight down
the recipient's socket if they're connected — try it with a second token/connection
for `testuser2` / `testpass2` to see a message arrive on that socket.

## Package layout

- `config` — Spring Security and WebSocket wiring.
- `security` — the handshake-time JWT validation.
- `websocket` — the WebSocket handler, the incoming message DTO, and the in-memory
  user id → session registry.
- `kafka` — the outbound message event and publisher that sends it to Kafka, plus
  the delivery event and listener that push a delivered message back down to the
  recipient's socket.
