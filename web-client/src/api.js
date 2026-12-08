const KEYCLOAK_URL = import.meta.env.VITE_KEYCLOAK_URL ?? 'http://localhost:8080'
const REALM = import.meta.env.VITE_KEYCLOAK_REALM ?? 'parley'
const CLIENT_ID = import.meta.env.VITE_KEYCLOAK_CLIENT_ID ?? 'gateway-test-client'
export const GATEWAY_WS_URL = import.meta.env.VITE_GATEWAY_WS_URL ?? 'ws://localhost:8081/ws'

// Resource Owner Password Credentials grant: fine for this dev-only client,
// never use this flow against a real identity provider in production.
export async function login(username, password) {
  const response = await fetch(`${KEYCLOAK_URL}/realms/${REALM}/protocol/openid-connect/token`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/x-www-form-urlencoded' },
    body: new URLSearchParams({
      client_id: CLIENT_ID,
      grant_type: 'password',
      username,
      password,
    }),
  })

  if (!response.ok) {
    const body = await response.json().catch(() => ({}))
    throw new Error(body.error_description ?? 'Login failed')
  }

  const { access_token: accessToken } = await response.json()
  return { accessToken, userId: decodeSub(accessToken) }
}

// JWTs are just base64url(header).base64url(payload).signature - no library
// needed to read the "sub" claim back out client-side.
function decodeSub(token) {
  const payload = token.split('.')[1]
  const json = atob(payload.replace(/-/g, '+').replace(/_/g, '/'))
  return JSON.parse(json).sub
}
