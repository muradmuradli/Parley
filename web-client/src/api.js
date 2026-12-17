const KEYCLOAK_URL = import.meta.env.VITE_KEYCLOAK_URL ?? 'http://localhost:8080'
const REALM = import.meta.env.VITE_KEYCLOAK_REALM ?? 'parley'
const CLIENT_ID = import.meta.env.VITE_KEYCLOAK_CLIENT_ID ?? 'gateway-test-client'
export const GATEWAY_WS_URL = import.meta.env.VITE_GATEWAY_WS_URL ?? 'ws://localhost:8081/ws'
const GATEWAY_HTTP_URL = import.meta.env.VITE_GATEWAY_HTTP_URL ?? 'http://localhost:8081'
const MESSAGE_SERVICE_URL = import.meta.env.VITE_MESSAGE_SERVICE_URL ?? 'http://localhost:8082'

// Single-page app, no router - always comes back to the same URL it left from.
const REDIRECT_URI = `${window.location.origin}/`

const TOKEN_ENDPOINT = `${KEYCLOAK_URL}/realms/${REALM}/protocol/openid-connect/token`
const PKCE_VERIFIER_KEY = 'parley_pkce_verifier'
const PKCE_STATE_KEY = 'parley_pkce_state'

// Authorization Code + PKCE: the browser never sees a password, just
// redirects to Keycloak's own login page and comes back with a one-time
// code. No client secret, since a public SPA can't keep one.
export async function startLogin() {
  const verifier = randomUrlSafeString()
  const challenge = await sha256Base64Url(verifier)
  const state = randomUrlSafeString()

  sessionStorage.setItem(PKCE_VERIFIER_KEY, verifier)
  sessionStorage.setItem(PKCE_STATE_KEY, state)

  const authUrl = new URL(`${KEYCLOAK_URL}/realms/${REALM}/protocol/openid-connect/auth`)
  authUrl.searchParams.set('client_id', CLIENT_ID)
  authUrl.searchParams.set('redirect_uri', REDIRECT_URI)
  authUrl.searchParams.set('response_type', 'code')
  authUrl.searchParams.set('scope', 'openid')
  authUrl.searchParams.set('code_challenge', challenge)
  authUrl.searchParams.set('code_challenge_method', 'S256')
  authUrl.searchParams.set('state', state)

  window.location.assign(authUrl.toString())
}

export function isAuthCallback() {
  const params = new URLSearchParams(window.location.search)
  return params.has('code') || params.has('error')
}

// Exchanges the redirect's one-time code for tokens. Reads sessionStorage
// rather than localStorage so two tabs mid-login (e.g. signing in as
// testuser and testuser2 side by side) never share or clobber each other's
// verifier/state.
export async function completeLogin() {
  const params = new URLSearchParams(window.location.search)
  const error = params.get('error')
  const code = params.get('code')
  const state = params.get('state')
  const expectedState = sessionStorage.getItem(PKCE_STATE_KEY)
  const verifier = sessionStorage.getItem(PKCE_VERIFIER_KEY)
  sessionStorage.removeItem(PKCE_STATE_KEY)
  sessionStorage.removeItem(PKCE_VERIFIER_KEY)
  clearCallbackParams()

  if (error) {
    throw new Error(params.get('error_description') ?? error)
  }
  if (!code || !state || state !== expectedState || !verifier) {
    throw new Error('Login callback was missing or did not match the request that started it')
  }

  const response = await fetch(TOKEN_ENDPOINT, {
    method: 'POST',
    headers: { 'Content-Type': 'application/x-www-form-urlencoded' },
    body: new URLSearchParams({
      client_id: CLIENT_ID,
      grant_type: 'authorization_code',
      code,
      redirect_uri: REDIRECT_URI,
      code_verifier: verifier,
    }),
  })
  if (!response.ok) {
    const body = await response.json().catch(() => ({}))
    throw new Error(body.error_description ?? 'Login failed')
  }
  return toSession(await response.json())
}

export async function refreshSession(refreshToken) {
  const response = await fetch(TOKEN_ENDPOINT, {
    method: 'POST',
    headers: { 'Content-Type': 'application/x-www-form-urlencoded' },
    body: new URLSearchParams({
      client_id: CLIENT_ID,
      grant_type: 'refresh_token',
      refresh_token: refreshToken,
    }),
  })
  if (!response.ok) {
    throw new Error('Session refresh failed')
  }
  return toSession(await response.json())
}

// Revokes the refresh token server-side so it can't be replayed. Best-effort:
// the caller clears local state regardless, since there's nothing useful to
// do locally if Keycloak happens to be unreachable at sign-out time.
export async function logout(refreshToken) {
  try {
    await fetch(`${KEYCLOAK_URL}/realms/${REALM}/protocol/openid-connect/logout`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/x-www-form-urlencoded' },
      body: new URLSearchParams({ client_id: CLIENT_ID, refresh_token: refreshToken }),
    })
  } catch {
    // best-effort, see above
  }
}

// One page of a single conversation, oldest-first within the page. Omit
// `before` for the most recent page; pass the oldest loaded message's sentAt
// to ask for the page just before it. Returns {messages, hasMore}.
export async function fetchHistory(accessToken, otherUserId, { before, limit } = {}) {
  const url = new URL(`${MESSAGE_SERVICE_URL}/api/messages/history`)
  url.searchParams.set('otherUserId', otherUserId)
  if (before) url.searchParams.set('before', before)
  if (limit) url.searchParams.set('limit', limit)
  const response = await fetch(url, {
    headers: { Authorization: `Bearer ${accessToken}` },
  })
  if (!response.ok) {
    throw new Error(`Failed to load message history: ${response.status}`)
  }
  return response.json()
}

// One row per person the caller has exchanged messages with, newest first -
// message-service derives this from history itself, usernames included.
export async function fetchConversations(accessToken) {
  const response = await fetch(`${MESSAGE_SERVICE_URL}/api/messages/conversations`, {
    headers: { Authorization: `Bearer ${accessToken}` },
  })
  if (!response.ok) {
    throw new Error(`Failed to load conversations: ${response.status}`)
  }
  return response.json()
}

// message-service looks this up via its own Keycloak service account - the
// browser never gets admin-level Keycloak access itself.
export async function searchUsers(accessToken, query) {
  const url = new URL(`${MESSAGE_SERVICE_URL}/api/users/search`)
  url.searchParams.set('q', query)
  const response = await fetch(url, {
    headers: { Authorization: `Bearer ${accessToken}` },
  })
  if (!response.ok) {
    throw new Error(`Failed to search users: ${response.status}`)
  }
  return response.json()
}

// A one-shot snapshot of who's online right now, among the given ids, plus a
// last-seen time for anyone who isn't - after this, presence changes arrive
// live over the gateway's WebSocket instead, so the caller isn't expected to
// poll this. Returns {[userId]: {online, lastSeenAt}}.
export async function fetchPresence(accessToken, userIds) {
  if (userIds.length === 0) return {}
  const url = new URL(`${GATEWAY_HTTP_URL}/api/presence`)
  url.searchParams.set('userIds', userIds.join(','))
  const response = await fetch(url, {
    headers: { Authorization: `Bearer ${accessToken}` },
  })
  if (!response.ok) {
    throw new Error(`Failed to load presence: ${response.status}`)
  }
  return response.json()
}

function toSession(tokenResponse) {
  const claims = decodeClaims(tokenResponse.access_token)
  return {
    accessToken: tokenResponse.access_token,
    refreshToken: tokenResponse.refresh_token,
    userId: claims.sub,
    username: claims.preferred_username,
    expiresAt: claims.exp * 1000,
  }
}

// JWTs are just base64url(header).base64url(payload).signature - no library
// needed to read claims back out client-side.
function decodeClaims(token) {
  const payload = token.split('.')[1]
  const json = atob(payload.replace(/-/g, '+').replace(/_/g, '/'))
  return JSON.parse(json)
}

function clearCallbackParams() {
  const url = new URL(window.location.href)
  url.search = ''
  window.history.replaceState({}, '', url.toString())
}

function randomUrlSafeString() {
  return base64UrlEncode(crypto.getRandomValues(new Uint8Array(32)))
}

async function sha256Base64Url(value) {
  const digest = await crypto.subtle.digest('SHA-256', new TextEncoder().encode(value))
  return base64UrlEncode(new Uint8Array(digest))
}

function base64UrlEncode(bytes) {
  const binary = String.fromCharCode(...bytes)
  return btoa(binary).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '')
}
