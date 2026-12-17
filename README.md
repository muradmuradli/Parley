# Parley

A quiet, minimal direct-messenger. No feeds, no groups, no algorithmic anything —
just finding someone by username and talking to them, one conversation at a time.

Parley is a small distributed system, built less to be a product and more to work
through the real problems that come with one: SSO you don't roll yourself, delivery
that still finds you when you're connected to a different server than whoever sent
the message, and a UI that treats the data it doesn't have as honestly as the data
it does.

![Parley's chat screen, showing a sidebar of conversations and an open thread](docs/screenshot.png)

## What it does

- **Sign in via Keycloak** — Authorization Code + PKCE, with Keycloak's own login,
  registration, and password-reset pages restyled to look like part of Parley
  rather than stock Keycloak.
- **Find someone and talk to them** — search by username, start a conversation,
  and see it appear as a thread in the sidebar alongside everyone else you've
  messaged, newest first.
- **History that scales with one conversation, not all of them** — opening a
  thread loads its most recent messages, with "load earlier" fetching further
  back a page at a time, rather than the whole history on every visit.
- **Real-time delivery** — messages arrive over a WebSocket the instant they're
  sent, to whichever server instance the recipient happens to be connected to.
- **Presence, with a memory** — a small dot on an avatar shows whether that
  person is online right now, kept live over the same WebSocket, no polling;
  when they're not, a thread's header says how long ago they were.
- **Typing indicators** — see "typing" appear in a thread's header the moment
  the other person starts, and disappear within seconds of them stopping, even
  if their tab closes uncleanly without saying so.
- **Read receipts** — a "Seen" caption under your last message in a thread, the
  moment the other person has actually opened it, not before.
- **Unread counts** — a badge on each sidebar conversation for exactly how many
  of their messages you haven't opened yet, backed by the same `readAt` data as
  the receipts above, not a separate guess.
- **Browser notifications** — a message that arrives while the tab isn't
  visible pops a native notification, the one case the UI itself can't cover.
- **Responsive, down to the transition** — below 768px, the sidebar and the open
  thread become two full-width panes instead of a cramped split view, and moving
  between them slides like a native app's navigation stack, not an instant swap.

## Architecture

```mermaid
flowchart LR
    subgraph Client
        web[web-client<br/>React SPA]
    end

    subgraph Identity
        kc[Keycloak<br/>auth + user directory]
    end

    subgraph Backend
        gw[realtime-gateway<br/>WebSocket + presence]
        ms[message-service<br/>REST + persistence]
    end

    subgraph Infra
        pg[(Postgres)]
        redis[(Redis)]
        kafka[(Kafka)]
    end

    web -- "Auth Code + PKCE" --> kc
    web -- "WebSocket: send/receive,<br/>presence" --> gw
    web -- "REST: history, conversations,<br/>user search, presence snapshot" --> ms
    web -- "REST: presence snapshot" --> gw

    gw -- validates JWT --> kc
    ms -- validates JWT,<br/>looks up usernames --> kc

    gw -- "messages.outbound" --> kafka
    kafka -- "messages.outbound" --> ms
    ms -- "messages.delivery" --> kafka
    kafka -- "messages.delivery" --> gw

    ms --> pg
    gw <-- "who's connected<br/>to which instance" --> redis
```

Two backend services, each with one job:

- **`realtime-gateway`** holds the WebSocket connections, authenticates them at
  handshake time, and knows — via Redis, shared across however many instances are
  running — which instance holds which user's socket, so a delivery always finds
  them regardless of which instance actually received it from Kafka.
- **`message-service`** has no socket of its own. It consumes messages off Kafka,
  persists them to Postgres, and serves the REST API a client uses for everything
  that isn't a live event: history, the conversation list, and username search
  (proxied to Keycloak's admin API, since there's no separate user profile store).

Neither service talks to the other directly — Kafka is the only connection between
them, which is what lets either one be restarted, redeployed, or scaled out without
the other needing to know.

## Sending a message

```mermaid
sequenceDiagram
    participant A as Sender (browser)
    participant GW as realtime-gateway
    participant K as Kafka
    participant MS as message-service
    participant PG as Postgres
    participant B as Recipient (browser)

    A->>GW: WebSocket: {recipientId, content}
    GW->>K: publish to messages.outbound
    K->>MS: consume
    MS->>PG: persist Message
    MS->>K: publish DeliveryEvent to messages.delivery
    K->>GW: consume
    Note over GW: look up recipient's instance<br/>in Redis (PresenceRegistry)
    GW->>B: push over recipient's WebSocket
```

A message is never echoed back to the sender over the socket — the sender adds it
to their own view locally the moment they send it — and if the recipient isn't
connected anywhere, the delivery is simply dropped; it's still sitting in Postgres
for them to pick up via the history endpoint next time they're online.

## History & pagination

`GET /api/messages/history` is scoped to one conversation and one page at a
time — the most recent 30 messages by default, cursor-paginated by `sentAt`
rather than offset, so "give me the next page back" means "where `sentAt` is
before the oldest one I've already got," not "skip N rows and hope nothing
shifted underneath." Opening a thread fetches only its own first page; a "Load
earlier messages" button above the oldest loaded message asks for the next one
back, as many times as there's history to ask for. The conversation list
(`/api/messages/conversations`) is unaffected by any of this — it was never the
one that scaled with a single conversation's length, only with how many
different people someone's talked to, and it's answered by its own aggregate
query against Postgres rather than derived from anyone's full history.

## Presence

```mermaid
sequenceDiagram
    participant U as User connects
    participant GW1 as realtime-gateway<br/>(instance A)
    participant R as Redis
    participant GW2 as realtime-gateway<br/>(instance B)
    participant C as Everyone else connected

    U->>GW1: WebSocket handshake
    GW1->>R: presence:userId = instanceA
    GW1->>R: publish on presence.events
    R->>GW1: fan out (every instance subscribes)
    R->>GW2: fan out
    GW1->>C: push {type: presence, online: true}
    GW2->>C: push {type: presence, online: true}
```

The same Redis record that `realtime-gateway` already needed for message routing
(which instance holds which user's socket) doubles as the source of truth for
presence. A connect or disconnect is broadcast once, over a channel every instance
subscribes to, and each instance relays it to its own locally-connected clients —
live, with a REST snapshot (`GET /api/presence`) only for seeding a client's state
before it's seen any live events yet.

Going offline writes one more thing alongside deleting that record: a plain
timestamp, `presence:last-seen:<userId>`, with no expiry — there's no reason to
forget it just because it's old. Going back online doesn't touch it; it's only
ever read when a lookup already knows someone isn't connected, so a stale value
never gets a chance to contradict a fresher "online."

## Typing indicators

Routed the same way a chat message is — `realtime-gateway` looks up which
instance holds the recipient's socket in that same Redis record and forwards the
signal there — except it skips Kafka and `message-service` entirely. There's
nothing here worth persisting: a typing signal that arrives after the recipient's
gone is just dropped, the same way it would be if it were never sent.

## Read receipts

```mermaid
sequenceDiagram
    participant B as Reader (browser)
    participant GW as realtime-gateway
    participant K as Kafka
    participant MS as message-service
    participant PG as Postgres
    participant A as Original sender (browser)

    B->>GW: WebSocket: {type: read, otherUserId}
    GW->>K: publish to messages.read
    K->>MS: consume
    MS->>PG: bulk UPDATE readAt where sender = otherUserId<br/>and readAt is null
    Note over MS: nothing to report?<br/>stop here - no receipt sent
    MS->>K: publish to messages.read.receipt
    K->>GW: consume
    Note over GW: look up sender's instance<br/>in Redis (PresenceRegistry)
    GW->>A: push {type: read, readerId, readAt}
```

Unlike typing, a read has to survive the other person being offline, so it
follows the same Kafka-and-Postgres path a chat message does rather than typing's
shortcut straight through Redis. The update only ever moves `readAt` forward, and
only publishes a receipt when it actually changed something — opening a thread
you've already read, or a message arriving in one that's already open, fires the
same WebSocket frame on the wire every time, but most of those calls have nothing
new to say. The UI reflects that narrowly, too: a "Seen" caption under the most
recent message you sent, not a checkmark on every bubble.

The same `readAt` column backs the sidebar's unread badges, counted off the
conversations endpoint rather than a separate query: how many of a given
conversation's messages are addressed to you with `readAt` still `null`. No new
plumbing was needed for it — just a count alongside the delivery data the
conversations endpoint already assembled.

## Tech stack

| | |
|---|---|
| **Frontend** | React 19, Vite, plain CSS (no framework) |
| **Backend** | Java 21, Spring Boot 4, Spring Security (OAuth2 resource server), Spring Data JPA, Spring for Apache Kafka, Spring Data Redis |
| **Identity** | Keycloak 26 (Authorization Code + PKCE, custom theme) |
| **Data & messaging** | PostgreSQL, Redis, Apache Kafka |
| **Local infra** | Docker Compose (+ Mailpit as a disposable SMTP catcher for Keycloak's verification/reset emails) |

## Repo layout

| Service | What it's for | Docs |
|---|---|---|
| [`web-client`](web-client) | The React SPA — login, sidebar, threads, search, presence. | [README](web-client/README.md) |
| [`realtime-gateway`](realtime-gateway) | WebSocket entry point: connections, delivery routing, presence. | [README](realtime-gateway/README.md) |
| [`message-service`](message-service) | Persistence and REST API: history, conversations, user search. | [README](message-service/README.md) |
| [`infra`](infra) | Docker Compose for Postgres, Redis, Kafka, Keycloak (with realm + theme), Mailpit. | — |

Each service's own README goes into far more detail than this one — package
layout, every endpoint, how multi-instance delivery actually works end to end —
this one is the map, not the territory.

## Running it locally

```bash
cd infra
docker compose up -d
```

Then, in separate terminals:

```bash
cd message-service && ./mvnw spring-boot:run   # needs KEYCLOAK_ADMIN_CLIENT_SECRET - see its README
cd realtime-gateway && ./mvnw spring-boot:run
cd web-client && npm install && npm run dev
```

Open http://localhost:5173 — it redirects straight to Keycloak's login page. Two
test users are seeded by the realm import: `testuser`/`testpass` and
`testuser2`/`testpass2`. Sign in as each in separate tabs to try messaging between
them.

## What's deliberately not here

No group chats, no media attachments, no message editing or deletion. Groups and
feeds are out of scope for what Parley is trying to be. Where the UI doesn't have
real data for something, it leaves the affordance out rather than faking it.
