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

Opening the app sends you straight to Keycloak's own login page (styled to match
Parley, not Keycloak's default look — see "Login pages" below) — there's no local
landing page or button first. Signed in already (a valid session in
`sessionStorage`)? You land straight in the chat instead. The local realm has two
test users: `testuser`/`testpass` and `testuser2`/`testpass2`. Sign in as each in a
separate browser tab (session state is kept in `sessionStorage`, scoped per tab,
specifically so this works — a normal tab and a private window aren't needed for
it anymore). The sidebar lists everyone you've already messaged, newest first;
click "New" to search for someone by username and start a conversation with them
instead.

Registration is also open: from the login page, "Register" creates a new account
(email + username + password) and sends a verification email before the account
can sign in. Locally there's no real mail server — the infra stack runs
[Mailpit](https://mailpit.axllent.org/) as a disposable SMTP catcher, so
verification and password-reset emails show up at http://localhost:8025 instead
of actually being delivered.

A page reload stays signed in (the session, including the refresh token, is kept
in that tab's `sessionStorage`); closing the tab signs out.

## Known limitations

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

## Persisting the open thread

Whichever conversation is open gets written to `sessionStorage` on every change,
the same scope as the session itself, so a reload lands back in it instead of the
empty "who would you like to talk to" state. The socket's `onopen` handler sends
a read receipt for it the moment the connection is actually up, covering both a
freshly restored thread (too early for `openThread`'s own signal to have done
anything, since nothing was connected yet) and an ordinary reconnect after a
drop. Signing out, or a forced sign-out from a failed token refresh, clears it
alongside the session, so it never reopens under a different account signed into
the same tab.

## Finding people

Typing in the search box calls `message-service`'s `GET /api/users/search`,
debounced by 250ms. That endpoint doesn't look users up in its own database —
there isn't one for profiles yet — it proxies the query to Keycloak's admin API,
authenticating as its own service-account client (`message-service`, client
credentials grant) rather than the caller's token, since a browser can't be
trusted with admin-level Keycloak access. The caller still needs a valid session
token to use the endpoint at all; they just don't need Keycloak admin rights to
search by username.

## Message history

Opening a thread fetches only that conversation's most recent page - 30
messages by default - not the caller's entire history across everyone they've
ever talked to. A "Load earlier messages" button appears above the oldest
loaded message whenever `message-service` reports more exist (`hasMore` in its
response), and clicking it asks for the page just before the one currently on
screen, by that oldest message's `sentAt`. The list grows upward without losing
your place: the scroll container's height is measured just before the older
page is prepended, and the scroll offset adjusted by the difference afterward,
so whatever you were looking at stays exactly where it was instead of the view
jumping. Opening a thread or a message arriving in it still jumps straight to
the bottom, same as always - "load earlier" is the one case that deliberately
doesn't.

## Presence

Every avatar next to someone you've actually got a conversation with — in the
sidebar and in an open thread — carries a small dot showing whether they're
connected right now. It's seeded with a one-time `GET /api/presence` snapshot
from `realtime-gateway` when the conversation list loads (or a new recipient is
opened), then kept live by `"presence"` frames pushed down the same WebSocket
already open for chat messages — no polling. The dot is left off entirely
(rather than guessed) for anyone presence hasn't loaded for yet.

An open thread's header goes further for whoever it's with: "Direct message"
while they're online, "Last seen 5m ago" (computed from the same presence data's
`lastSeenAt`) once they're not. If presence for them hasn't loaded, or they've
never been seen going offline since this started tracking it, it falls back to
"Direct message" rather than showing a made-up time.

## Typing indicators

Typing in the composer sends a `"typing"` WebSocket frame to whoever the thread
is open with, at most once every couple of seconds while you keep typing, plus
one more as soon as you pause for a few seconds or hit send. Their thread header
swaps its "Direct message" subtitle for an animated "typing" indicator for as
long as those keep arriving, and clears it the moment an explicit "stopped"
frame comes in — or, failing that (their tab closes, the network drops), on its
own after a few seconds of silence, so a missed "stopped" never leaves the
indicator stuck forever. This only ever tracks the single conversation you have
open; there's no "who's typing" state kept for threads in the background.

## Read receipts

Opening a thread, and any new message arriving while it's already open, sends a
`"read"` WebSocket frame for whoever that thread is with. When the other party
does the same for you, a "Seen" caption appears under the most recent message
you sent them — WhatsApp-style, on just that one bubble, not on every message
up to it. History's own per-message `readAt` seeds this on load, so it survives
a refresh; after that, live `"read"` frames over the same socket keep it current.
If the other person hasn't read your most recent message yet, there's simply no
caption — nothing here is guessed.

## Unread counts

A badge on a sidebar conversation shows how many of the other person's messages
you haven't opened yet — a count of that conversation's messages with your id as
recipient and a `null` `readAt`, computed by `message-service` alongside the rest
of the conversations list. Opening the thread clears it immediately, optimistic
about the read receipt that was just sent rather than waiting on the round trip
to confirm it; a message arriving in a thread that isn't open bumps it live, the
same way a new last-message preview does.

## Browser notifications

A message that arrives while the tab isn't visible (backgrounded, minimized,
another tab focused) shows a native browser notification — the one case where
nothing in the app's own UI would have shown it to anyone. Permission is
requested once per session, the first time `Chat` mounts, and silently skipped
from then on either way: no repeated prompting if it was denied, nothing to ask
if it's already granted. Each sender gets one notification at a time (new ones
from the same person replace the last via a shared `tag`, rather than piling
up), and clicking one focuses the tab and opens that thread — resolving the
sender's username at click time rather than when the notification was created,
since a stranger's name may only become known after the existing "unknown
sender" conversations re-fetch completes.

## Design

The chat screen (sidebar of conversations + thread view) uses the same visual
language as Keycloak's login pages — same fonts (DM Sans, Instrument Serif),
same warm/terracotta color tokens, same rounded-corner and shadow treatment —
so the two don't feel like different products stitched together. The tokens
live as CSS custom properties (`--pl-*`) in `src/App.css`, independent copies
of the ones in the Keycloak theme's `styles.css` since the two are served by
different apps with no shared build step.

## Login pages

Keycloak's own pages (sign in, register, forgot/reset password, verify email) run
a custom theme — `infra/keycloak/themes/parley/login/` — so they look like part of
Parley instead of stock Keycloak. The theme only restyles the HTML/CSS around
Keycloak's own templates (`parent=keycloak.v2` in `theme.properties`); the actual
form fields, CSRF handling, password rules and redirect logic are all still
Keycloak's, untouched — this app still never sees a password.

A couple of things that don't perfectly match the theme's visual mockup, by
Keycloak's own design rather than a limitation of the theme:
- Registration requires a "confirm password" field (the mockup didn't have one);
  Keycloak's registration form always validates it.
- After requesting a password reset, Keycloak shows the confirmation message back
  on the sign-in page (not a dedicated "check your inbox" screen) — that's where
  Keycloak's reset-credentials flow redirects to, by default.
- The one-time "email verified" / "link already used" pages fall back to
  Keycloak's own generic confirmation template (not reskinned beyond fonts and
  colors) rather than the theme's custom per-page layout — those are rendered
  from `base` theme, not `login.ftl`-style page files, at this point in the flow.
