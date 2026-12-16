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

// Chat.jsx persists which thread is open under this same key, scoped the same
// way - it belongs to the ending session's user, so it goes with it here
// rather than outliving a logout and reopening under whoever signs in next.
const OPEN_THREAD_KEY = 'parley_open_thread'

function clearStoredSession() {
  sessionStorage.removeItem(SESSION_KEY)
  sessionStorage.removeItem(OPEN_THREAD_KEY)
}

function App() {
  const [session, setSession] = useState(null)
  const [status, setStatus] = useState('loading') // loading | signed-out | signed-in
  const [error, setError] = useState(null)
  const refreshTimer = useRef(null)

  // Runs once on load: either finishes a Keycloak redirect, restores a
  // session that survived a page refresh, or sends the browser straight to
  // Keycloak's own login page - there's no local landing page to show first.
  useEffect(() => {
    async function init() {
      if (isAuthCallback()) {
        try {
          const fresh = await completeLogin()
          storeSession(fresh)
          setSession(fresh)
          setStatus('signed-in')
        } catch (err) {
          // Don't auto-redirect here: looping straight back into Keycloak
          // would hide whatever actually went wrong from the user.
          setError(err.message)
          setStatus('signed-out')
        }
        return
      }

      const stored = loadStoredSession()
      if (!stored) {
        startLogin()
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
        startLogin()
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
    startLogin()
  }

  if (status === 'signed-in' && session) {
    return <Chat session={session} onLogout={handleLogout} />
  }

  // Reached only when a Keycloak redirect came back with an error - every
  // other case either shows Chat above or has already navigated away to
  // Keycloak's login page via startLogin(), so there's nothing to render.
  if (error) {
    return (
      <div className="login-screen">
        <h1>Parley</h1>
        <p className="error">{error}</p>
        <button onClick={startLogin}>Try again</button>
      </div>
    )
  }

  return (
    <div className="login-screen">
      <p className="hint">Loading...</p>
    </div>
  )
}

export default App
