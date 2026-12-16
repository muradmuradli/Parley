# realtime-gateway

The WebSocket entry point for Parley. It holds WebSocket connections, authenticates
users against Keycloak at handshake time, tracks which user id is on which socket,
and publishes each chat message to Kafka for `message-service` to persist. It also
consumes delivery events back from Kafka and pushes them down to the recipient's
socket if they're connected — to *any* gateway instance, not just this one. Which
instance a user is on is tracked in Redis (see "Multiple instances" below), so
scaling the gateway out doesn't drop deliveries for users who land on a different
instance than whoever's consuming the Kafka event.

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

## Multiple instances

Run two instances on different ports (`--server.port=...`) against the same infra
and they'll deliver to each other's users correctly. How: each instance generates a
random id at startup (`GatewayInstanceId`) and, on every connect/disconnect, writes
`presence:<userId> -> <instanceId>` to Redis (`PresenceRegistry`). `DeliveryRouter`
(the Kafka consumer) looks up that mapping for the recipient and forwards the event
over a Redis pub/sub channel scoped to that one instance; `LocalDeliveryListener`
there picks it up and does the actual push to the local socket. Kafka's consumer
group still hands each event to only one instance, but that instance no longer needs
to be the one holding the socket — it's just relaying.

This doesn't track crash cleanup: if an instance dies without closing its sockets
(a kill, not a graceful shutdown), its presence entries stay in Redis pointing at a
dead instance until the user reconnects and overwrites them. Until then, deliveries
to that user go nowhere — no worse than before this existed, and message history
covers it once they're back.

## Presence

Every connect/disconnect also gets broadcast to every client, anywhere, as a
`{"type": "presence", "userId": "...", "online": true|false, "lastSeenAt": "..."}`
WebSocket frame — the `"type"` field is what lets a client tell this apart from a
plain chat message, which has no such field. `lastSeenAt` is only ever non-null
alongside `online: false`; there's nothing to report the moment someone connects.
This reuses the same `PresenceRegistry` as above, but fans out over a single
shared Redis channel (`presence.events`) that every instance subscribes to,
rather than one scoped to whichever instance holds a particular recipient's
socket — a presence change is relevant to everyone, not routed to one person.

Going offline writes a `presence:last-seen:<userId>` key alongside deleting the
live registry one — a plain ISO timestamp, no expiry, read back the next time
anyone asks about that user while they're disconnected. It's written once, right
when the registry entry is genuinely removed (same "only if this was truly the
last instance" guard as the broadcast itself), and never touched again until the
next time they go offline, so an old value is never at risk of overwriting a
newer "online."

A client that doesn't have a live connection open yet (or wants to know about
someone it hasn't exchanged a live event for) can also ask directly:

```bash
curl "http://localhost:8081/api/presence?userIds=<id1>,<id2>" \
  -H "Authorization: Bearer $TOKEN"
```

returns `{"<id1>": {"online": true, "lastSeenAt": null}, "<id2>": {"online": false,
"lastSeenAt": "..."}}`. This is meant as a one-time snapshot to seed state with
(e.g. when a client first loads its conversation list) — after that, the
WebSocket frames above are what keep it current, not polling this.

## Typing indicators

A client sends `{"type": "typing", "recipientId": "...", "isTyping": true|false}`
over the same WebSocket it sends chat messages on — the plain chat shape
(`{recipientId, content}`, no `"type"` field) and this one are just different
subsets of the same inbound frame, so the handler parses every incoming message
the same way before branching on `"type"`.

Unlike presence, a typing signal is relevant to exactly one person (whoever's on
the other end of that conversation), not everyone — so it's routed, the same way
a chat delivery is: `TypingRelay` looks up the recipient's instance in
`PresenceRegistry` and forwards it over a Redis channel scoped to that instance,
where `LocalTypingListener` pushes it down their socket as
`{"type": "typing", "recipientId": "...", "fromUserId": "...", "typing": true|false}`.
It deliberately never touches Kafka or `message-service` at all — there's nothing
here worth persisting or durably queuing, so routing happens directly off the
inbound WebSocket frame instead of waiting on a round trip through a Kafka topic
the way a real chat message does. If the recipient isn't connected anywhere, the
signal is simply dropped; there's no history for a typing indicator to catch up
on later the way there is for a missed message.

## Read receipts

A client sends `{"type": "read", "otherUserId": "..."}` over the same WebSocket —
"I've read everything `otherUserId` has sent me, up to now." Unlike typing, this
has to survive the other person being offline, so it's routed through Kafka and
`message-service` the same way a chat send is, not relayed directly off the
inbound frame: `ReadReceiptPublisher` publishes it to `messages.read` for
`message-service` to persist (a bulk `UPDATE ... WHERE readAt IS NULL`, so it only
ever moves forward and a stale signal can't un-read something already marked
read). If that update actually changed something, `message-service` publishes to
`messages.read.receipt`; `ReadReceiptRouter` consumes that, looks up the original
sender's instance in `PresenceRegistry` the same way `DeliveryRouter` does, and
`LocalReadReceiptListener` pushes
`{"type": "read", "otherUserId": "...", "readerId": "...", "readAt": "..."}` down
their socket if they're still connected. A client that already knows everything's
read gets no new frame for saying so again — `message-service` only publishes a
receipt when a row actually changed.

## Package layout

- `config` — Spring Security, WebSocket, and Redis pub/sub wiring.
- `security` — the handshake-time JWT validation.
- `websocket` — the WebSocket handler, the inbound frame DTO, and the in-memory
  user id → session registry (local to this instance).
- `kafka` — the outbound message event and publisher that sends it to Kafka, the
  delivery event and router for chat messages, and the matching event, publisher
  and router pair for read receipts.
- `presence` — the Redis-backed userId → instance mapping, the channel-naming
  conventions for both per-instance delivery routing and the shared presence
  broadcast, and the listeners that do the actual local pushes for each.
- `typing` — the per-recipient typing-signal relay and its channel-naming
  convention, parallel to (but independent of) `presence`'s delivery routing.
- `readreceipts` — the per-instance channel-naming convention and local-push
  listener for read receipts, parallel to `presence`'s delivery routing but with
  its own channel so a receipt is never mistaken for a chat delivery or a typing
  signal.
- `web` — the REST presence snapshot endpoint.
