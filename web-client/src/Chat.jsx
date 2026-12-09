import { useEffect, useRef, useState } from 'react'
import { fetchHistory, GATEWAY_WS_URL } from './api'

export default function Chat({ session, onLogout }) {
  const [recipientId, setRecipientId] = useState('')
  const [draft, setDraft] = useState('')
  const [messages, setMessages] = useState([])
  const [status, setStatus] = useState('connecting')
  const socketRef = useRef(null)

  useEffect(() => {
    // Prepended rather than replacing the array outright, so a live message
    // that arrives over the socket before this resolves isn't wiped out.
    fetchHistory(session.accessToken)
      .then((history) => {
        const past = history.map((m) => ({
          kind: m.senderId === session.userId ? 'sent' : 'received',
          ...m,
        }))
        setMessages((prev) => [...past, ...prev])
      })
      .catch((err) => {
        setMessages((prev) => [...prev, { kind: 'error', text: err.message }])
      })
  }, [session.accessToken, session.userId])

  useEffect(() => {
    let stopped = false
    let reconnectTimer
    let attempt = 0

    function connect() {
      const socket = new WebSocket(`${GATEWAY_WS_URL}?access_token=${session.accessToken}`)
      socketRef.current = socket

      socket.onopen = () => {
        attempt = 0
        setStatus('connected')
      }

      // Reconnects with capped exponential backoff on any drop - gateway restart,
      // network blip, whatever - unless this effect itself closed the socket
      // (unmount, or session.accessToken changing). Doesn't handle token expiry:
      // if the token's simply gone stale, this will keep retrying with the same
      // one and keep failing, same as the rest of this app's no-refresh-token setup.
      socket.onclose = () => {
        if (stopped) return
        setStatus('reconnecting')
        const delay = Math.min(1000 * 2 ** attempt, 15000)
        attempt += 1
        reconnectTimer = setTimeout(connect, delay)
      }

      socket.onerror = () => setStatus('error')

      // The gateway only pushes DeliveryEvents here for messages sent TO this
      // user - what this user sends is added to the list locally in send().
      socket.onmessage = (event) => {
        const payload = JSON.parse(event.data)
        if (payload.error) {
          setMessages((prev) => [...prev, { kind: 'error', text: payload.error }])
          return
        }
        setMessages((prev) => [...prev, { kind: 'received', ...payload }])
      }
    }

    connect()

    return () => {
      stopped = true
      clearTimeout(reconnectTimer)
      socketRef.current?.close()
    }
  }, [session.accessToken])

  function send(event) {
    event.preventDefault()
    if (!recipientId.trim() || !draft.trim()) return
    if (socketRef.current?.readyState !== WebSocket.OPEN) return

    socketRef.current.send(JSON.stringify({ recipientId, content: draft }))
    setMessages((prev) => [
      ...prev,
      { kind: 'sent', senderId: session.userId, recipientId, content: draft, sentAt: new Date().toISOString() },
    ])
    setDraft('')
  }

  return (
    <div className="chat-screen">
      <header>
        <div>
          <strong>Signed in as:</strong> <code>{session.userId}</code>
        </div>
        <div className="status">
          status: {status} <button onClick={onLogout}>Sign out</button>
        </div>
      </header>

      <p className="hint">
        Copy your user id above and paste it as the recipient id in the other
        browser tab to send messages back this way.
      </p>

      <div className="messages">
        {messages.length === 0 && <p className="hint">No messages yet.</p>}
        {messages.map((m, i) => (
          <div key={i} className={`message ${m.kind}`}>
            {m.kind === 'error' ? (
              <span>Error: {m.text}</span>
            ) : (
              <>
                <span className="meta">
                  {m.kind === 'sent' ? 'to' : 'from'}{' '}
                  <code>{m.kind === 'sent' ? m.recipientId : m.senderId}</code>
                </span>
                <span className="content">{m.content}</span>
              </>
            )}
          </div>
        ))}
      </div>

      <form className="composer" onSubmit={send}>
        <input
          placeholder="Recipient user id"
          value={recipientId}
          onChange={(e) => setRecipientId(e.target.value)}
        />
        <input
          placeholder="Message"
          value={draft}
          onChange={(e) => setDraft(e.target.value)}
        />
        <button type="submit">Send</button>
      </form>
    </div>
  )
}
