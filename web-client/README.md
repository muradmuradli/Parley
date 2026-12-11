# web-client

A minimal React UI for Parley. Logs in against Keycloak via Authorization Code +
PKCE, loads past messages from `message-service`, opens a WebSocket to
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

Defaults assume the standard local setup (Keycloak on 8080, gateway on 8081,
message-service on 8082). Override via a `.env` file (see `.env.example`) if
yours differs.

## Trying it out

Click "Sign in with Keycloak" — it redirects to Keycloak's own login page, not a
form on this site. The local realm has two test users: `testuser`/`testpass` and
`testuser2`/`testpass2`. Sign in as each in a separate browser tab (session state
is kept in `sessionStorage`, scoped per tab, specifically so this works — a normal
tab and a private window aren't needed for it anymore). Each screen shows your own
user id — copy it from one tab and paste it as the "Recipient user id" in the
other to send a message that way.

A page reload stays signed in (the session, including the refresh token, is kept
in that tab's `sessionStorage`); closing the tab signs out.

## Known limitations

- History is a single flat timeline (everything you've sent or received,
  across every other user), not per-conversation threads — there's no concept
  of "a chat with X" yet, just one list.

If the WebSocket drops — the gateway restarts, a network blip — the client
reconnects on its own with capped exponential backoff; the status indicator
shows `reconnecting` in the meantime. An access token nearing expiry is
refreshed proactively in the background (see "Login" below), so this isn't the
token-expiry problem it used to be — only an actual outage looks like repeated
reconnects now.

## Login

Authorization Code + PKCE against Keycloak: `startLogin()` redirects the browser
to Keycloak's `/auth` endpoint with a generated PKCE challenge; Keycloak redirects
back with a one-time code; `completeLogin()` exchanges it for an access + refresh
token pair, without this app ever handling the password itself. The access token
is refreshed in the background roughly 30 seconds before it expires, for as long
as the tab stays open, using the refresh token — so a long-running session doesn't
degrade into the WebSocket failing to reconnect with a stale token. Signing out
revokes the refresh token server-side (best-effort) and clears local state.

The Keycloak client (`gateway-test-client`) is a public client — no secret, since
a browser app can't keep one — with both the standard (Authorization Code) flow
and direct access grants (Resource Owner Password Credentials) enabled; the latter
is kept only for the `curl`-based manual testing in `realtime-gateway`'s README,
not used by this app.
