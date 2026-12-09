# web-client

A minimal React UI for Parley. Logs in against Keycloak, loads past messages from
`message-service`, opens a WebSocket to `realtime-gateway`, and sends/receives chat
messages.

## Run it

Requires the infra stack (`../infra/docker-compose.yml`) plus both
`realtime-gateway` and `message-service` running — see the main tutorial for
how to start those.

```bash
npm install
npm run dev
```

Opens on http://localhost:5173.

## Config

Defaults assume the standard local setup (Keycloak on 8080, gateway on 8081,
message-service on 8082). Override via a `.env` file (see `.env.example`) if
yours differs.

## Trying it out

The local Keycloak realm has two test users: `testuser`/`testpass` and
`testuser2`/`testpass2`. Sign in as each in a separate browser tab (or one
normal + one private window, since login state isn't persisted across tabs
yet). Each screen shows your own user id — copy it from one tab and paste it
as the "Recipient user id" in the other to send a message that way.

## Known limitations

- History is a single flat timeline (everything you've sent or received,
  across every other user), not per-conversation threads — there's no concept
  of "a chat with X" yet, just one list.
- Login only supports the Resource Owner Password Credentials grant (plain
  username/password form) — fine for local dev, not how a real OAuth login
  should work.

If the WebSocket drops — the gateway restarts, a network blip — the client
reconnects on its own with capped exponential backoff; the status indicator
shows `reconnecting` in the meantime. It doesn't handle an expired access
token, since nothing here refreshes one: a dead token means it keeps retrying
and keeps failing, same as a real network outage would just look different.
