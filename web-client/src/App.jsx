import { useState } from 'react'
import { login } from './api'
import Chat from './Chat'
import './App.css'

function App() {
  const [session, setSession] = useState(null) // { accessToken, userId }
  const [username, setUsername] = useState('testuser')
  const [password, setPassword] = useState('testpass')
  const [error, setError] = useState(null)
  const [loggingIn, setLoggingIn] = useState(false)

  async function handleLogin(event) {
    event.preventDefault()
    setError(null)
    setLoggingIn(true)
    try {
      const { accessToken, userId } = await login(username, password)
      setSession({ accessToken, userId })
    } catch (err) {
      setError(err.message)
    } finally {
      setLoggingIn(false)
    }
  }

  if (session) {
    return <Chat session={session} onLogout={() => setSession(null)} />
  }

  return (
    <div className="login-screen">
      <h1>Parley</h1>
      <form onSubmit={handleLogin}>
        <label>
          Username
          <input value={username} onChange={(e) => setUsername(e.target.value)} />
        </label>
        <label>
          Password
          <input
            type="password"
            value={password}
            onChange={(e) => setPassword(e.target.value)}
          />
        </label>
        <button type="submit" disabled={loggingIn}>
          {loggingIn ? 'Signing in...' : 'Sign in'}
        </button>
        {error && <p className="error">{error}</p>}
      </form>
      <p className="hint">
        Local dev users: <code>testuser</code>/<code>testpass</code> and{' '}
        <code>testuser2</code>/<code>testpass2</code>. Sign in as each in a
        separate browser tab to chat between them.
      </p>
    </div>
  )
}

export default App
