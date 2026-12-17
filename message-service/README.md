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

Read receipts follow the mirror image of that path. `realtime-gateway` publishes
to `messages.read` when a client says it's read everything a given sender has sent
it; `ReadReceiptIngestListener` here consumes it and runs a bulk
`update Message set readAt = ... where senderId = ... and recipientId = ... and
readAt is null` via `MessageRepository.markAsRead` — the `readAt is null` guard
means a stale or repeated "read" signal can only ever move things forward, never
back. Only if that actually changed a row does it publish a `ReadReceiptEvent` to
`messages.read.receipt`, for `realtime-gateway` to push to the original sender if
they're connected; a redundant "I've read up to now" (opening a thread you've
already read) changes nothing and gets no receipt sent back.

## History API

```bash
curl -H "Authorization: Bearer $TOKEN" \
  "http://localhost:8082/api/messages/history?otherUserId=$OTHER_ID"
```

One conversation at a time, one page at a time, newest page first - not a
single caller's entire history across everyone they've ever messaged. Returns
`{messages, hasMore}`: up to `limit` messages (default and max-sane-request 30,
hard cap 100) with that conversation partner, oldest-first within the page,
each with a `readAt` that's `null` until the recipient's client has said it's
seen it, plus whether an older page still exists. Add `&before=<ISO instant>`
(the oldest message already loaded, by `sentAt`) to ask for the page just
before it - that's how a client implements "load earlier messages" without
ever fetching more than one page's worth of rows. The caller is whoever the
bearer token's `sub` claim says it is - there's no id parameter for that side
of it, so there's no way to request another user's history. See
`realtime-gateway`'s README for how to get a token from Keycloak.

A conversation-pair index (`senderId, recipientId, sentAt` and its mirror) backs
the query that serves this; without it, finding "the next 30 messages older
than this one" in a given pair would mean scanning every message the table
holds, not just that conversation's.

## Conversations API

```bash
curl -H "Authorization: Bearer $TOKEN" http://localhost:8082/api/messages/conversations
```

Returns
`[{otherUserId, otherUsername, lastMessage, lastMessageAt, lastMessageFromMe, unreadCount}]`,
one row per person the caller has exchanged messages with, newest conversation
first — the "who have I talked to" list a client renders as a sidebar, next to
the paginated `history` endpoint's per-conversation timeline. Each half of a row
comes from its own small Postgres query against the whole `messages` table
(a `ROW_NUMBER()` window query for the latest message per other party, a
`GROUP BY` for unread counts) rather than loading the caller's full history into
memory to group client-side - the earlier approach this replaced, which got
slower the longer anyone's history got, regardless of how many people were
actually in it. `otherUsername` is resolved the same way the search endpoint
resolves its results, one Keycloak admin lookup per distinct other party.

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

- `domain` — the `Message` JPA entity, including the conversation-pair indexes
  the history and conversations queries rely on.
- `repository` — Spring Data repository for `Message`: the cursor-paginated
  single-conversation query, the two native aggregate queries (and their row
  projections) behind the conversations list, and the bulk `markAsRead` update.
- `kafka` — the inbound message event and listener that ingest and persist a
  message, the delivery event and publisher that queue it back out for
  `realtime-gateway` to deliver, and the matching event/listener/publisher trio
  for read receipts.
- `web` — the history, conversations and user-search endpoints and the views
  they return.
- `keycloak` — `KeycloakUserDirectory`, which talks to Keycloak's admin API on the
  user-search and conversations endpoints' behalf.
- `config` — Spring Security/JWT wiring, mirroring `realtime-gateway`'s.
