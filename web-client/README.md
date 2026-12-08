# web-client

A minimal React UI for Parley. Logs in against Keycloak, opens a WebSocket to
`realtime-gateway`, and sends/receives chat messages.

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

Defaults assume the standard local setup (Keycloak on 8080, gateway on 8081).
Override via a `.env` file (see `.env.example`) if yours differs.

## Trying it out

The local Keycloak realm has two test users: `testuser`/`testpass` and
`testuser2`/`testpass2`. Sign in as each in a separate browser tab (or one
normal + one private window, since login state isn't persisted across tabs
yet). Each screen shows your own user id — copy it from one tab and paste it
as the "Recipient user id" in the other to send a message that way.

## Known limitations

- No message history: only messages sent while both tabs are open and
  connected will show up. There's no REST API yet to load past messages.
- Login only supports the Resource Owner Password Credentials grant (plain
  username/password form) — fine for local dev, not how a real OAuth login
  should work.
- No reconnect logic: if the gateway restarts, refresh the page.
