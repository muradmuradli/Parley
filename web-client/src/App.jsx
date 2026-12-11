import { useEffect, useRef, useState } from 'react'
import { completeLogin, isAuthCallback, logout, refreshSession, startLogin } from './api'
import Chat from './Chat'
import './App.css'

// sessionStorage, not localStorage: it's scoped per tab, same as the PKCE
// verifier/state in api.js, so signing in as testuser in one tab and
// testuser2 in another never cross-contaminates.
const SESSION_KEY = 'parley_session'

function loadStoredSession() {
  try {
    const raw = sessionStorage.getItem(SESSION_KEY)
    return raw ? JSON.parse(raw) : null
  } catch {
    return null
  }
}

function storeSession(session) {
  sessionStorage.setItem(SESSION_KEY, JSON.stringify(session))
}

function clearStoredSession() {
  sessionStorage.removeItem(SESSION_KEY)
}

function App() {
  const [session, setSession] = useState(null)
  const [status, setStatus] = useState('loading') // loading | signed-out | signed-in
  const [error, setError] = useState(null)
  const refreshTimer = useRef(null)

  // Runs once on load: either finishes a Keycloak redirect, restores a
  // session that survived a page refresh, or starts signed-out.
  useEffect(() => {
    async function init() {
      if (isAuthCallback()) {
        try {
          const fresh = await completeLogin()
          storeSession(fresh)
          setSession(fresh)
          setStatus('signed-in')
        } catch (err) {
          setError(err.message)
          setStatus('signed-out')
        }
        return
      }

      const stored = loadStoredSession()
      if (!stored) {
        setStatus('signed-out')
        return
      }
      if (stored.expiresAt > Date.now() + 5_000) {
        setSession(stored)
        setStatus('signed-in')
        return
      }
      try {
        const refreshed = await refreshSession(stored.refreshToken)
        storeSession(refreshed)
        setSession(refreshed)
        setStatus('signed-in')
      } catch {
        clearStoredSession()
        setStatus('signed-out')
      }
    }
    init()
  }, [])

  // Refreshes the access token shortly before it expires, for as long as the
  // tab stays open - so a long-running session never degrades into the
  // WebSocket reconnecting over and over with a token that's gone stale.
  useEffect(() => {
    if (!session) return undefined

    const delay = Math.max(session.expiresAt - Date.now() - 30_000, 5_000)
    refreshTimer.current = setTimeout(async () => {
      try {
        const refreshed = await refreshSession(session.refreshToken)
        storeSession(refreshed)
        setSession(refreshed)
      } catch {
        clearStoredSession()
        setSession(null)
        setStatus('signed-out')
      }
    }, delay)

    return () => clearTimeout(refreshTimer.current)
  }, [session])

  async function handleLogout() {
    if (session) await logout(session.refreshToken)
    clearStoredSession()
    setSession(null)
    setStatus('signed-out')
  }

  if (status === 'loading') {
    return (
      <div className="login-screen">
        <h1>Parley</h1>
        <p className="hint">Loading...</p>
      </div>
    )
  }

  if (status === 'signed-in' && session) {
    return <Chat session={session} onLogout={handleLogout} />
  }

  return (
    <div className="login-screen">
      <h1>Parley</h1>
      <button onClick={startLogin}>Sign in with Keycloak</button>
      {error && <p className="error">{error}</p>}
      <p className="hint">
        Local dev users: <code>testuser</code>/<code>testpass</code> and{' '}
        <code>testuser2</code>/<code>testpass2</code>. Sign in as each in a
        separate browser tab to chat between them.
      </p>
    </div>
  )
}

export default App
