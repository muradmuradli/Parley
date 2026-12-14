import { useEffect, useRef, useState } from 'react'
import { fetchConversations, fetchHistory, GATEWAY_WS_URL, searchUsers } from './api'

export default function Chat({ session, onLogout }) {
  const [conversations, setConversations] = useState([])
  const [recipient, setRecipient] = useState(null) // { id, username } | null - the open thread
  const [showSearch, setShowSearch] = useState(false)
  const [searchQuery, setSearchQuery] = useState('')
  const [searchResults, setSearchResults] = useState([])
  const [draft, setDraft] = useState('')
  const [messages, setMessages] = useState([])
  const [errors, setErrors] = useState([])
  const [status, setStatus] = useState('connecting')
  const socketRef = useRef(null)

  useEffect(() => {
    fetchConversations(session.accessToken)
      .then(setConversations)
      .catch((err) => setErrors((prev) => [...prev, err.message]))
  }, [session.accessToken])

  // Debounced username search, for starting a conversation with someone not
  // already in the sidebar - message-service proxies this to Keycloak's admin
  // API server-side, since the browser can't be trusted with that.
  useEffect(() => {
    const query = searchQuery.trim()
    if (!query) {
      setSearchResults([])
      return undefined
    }
    const timer = setTimeout(() => {
      searchUsers(session.accessToken, query)
        .then(setSearchResults)
        .catch(() => setSearchResults([]))
    }, 250)
    return () => clearTimeout(timer)
  }, [searchQuery, session.accessToken])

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
      .catch((err) => setErrors((prev) => [...prev, err.message]))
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
          setErrors((prev) => [...prev, payload.error])
          return
        }
        setMessages((prev) => [...prev, { kind: 'received', ...payload }])

        let knownSender = true
        setConversations((prev) => {
          const existing = prev.find((c) => c.otherUserId === payload.senderId)
          knownSender = Boolean(existing)
          if (!existing) return prev
          const rest = prev.filter((c) => c.otherUserId !== payload.senderId)
          return [
            { ...existing, lastMessage: payload.content, lastMessageAt: payload.sentAt, lastMessageFromMe: false },
            ...rest,
          ]
        })
        // First message from someone new - their username isn't known here,
        // so re-fetch the list and let message-service resolve it via Keycloak.
        if (!knownSender) {
          fetchConversations(session.accessToken)
            .then(setConversations)
            .catch((err) => setErrors((prev) => [...prev, err.message]))
        }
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
    if (!recipient || !draft.trim()) return
    if (socketRef.current?.readyState !== WebSocket.OPEN) return

    const sentAt = new Date().toISOString()
    socketRef.current.send(JSON.stringify({ recipientId: recipient.id, content: draft }))
    setMessages((prev) => [
      ...prev,
      { kind: 'sent', senderId: session.userId, recipientId: recipient.id, content: draft, sentAt },
    ])
    setConversations((prev) => {
      const rest = prev.filter((c) => c.otherUserId !== recipient.id)
      return [
        { otherUserId: recipient.id, otherUsername: recipient.username, lastMessage: draft, lastMessageAt: sentAt, lastMessageFromMe: true },
        ...rest,
      ]
    })
    setDraft('')
  }

  function openThread(user) {
    setRecipient(user)
    setShowSearch(false)
    setSearchQuery('')
    setSearchResults([])
  }

  function dismissError(index) {
    setErrors((prev) => prev.filter((_, i) => i !== index))
  }

  const threadMessages = recipient
    ? messages.filter((m) => m.senderId === recipient.id || m.recipientId === recipient.id)
    : []

  return (
    <div className="chat-screen">
      <header>
        <div>
          <strong>Signed in as:</strong> @{session.username ?? session.userId}
        </div>
        <div className="status">
          status: {status} <button onClick={onLogout}>Sign out</button>
        </div>
      </header>

      {errors.length > 0 && (
        <div className="errors">
          {errors.map((text, i) => (
            <div key={i} className="error-banner">
              <span>Error: {text}</span>
              <button type="button" onClick={() => dismissError(i)}>
                Dismiss
              </button>
            </div>
          ))}
        </div>
      )}

      <div className="chat-body">
        <aside className="sidebar">
          <div className="sidebar-header">
            <h2>Conversations</h2>
            <button type="button" onClick={() => setShowSearch((s) => !s)}>
              {showSearch ? 'Cancel' : 'New'}
            </button>
          </div>

          {showSearch && (
            <div className="recipient-picker">
              <input
                placeholder="Search by username..."
                value={searchQuery}
                onChange={(e) => setSearchQuery(e.target.value)}
                autoFocus
              />
              {searchResults.length > 0 && (
                <ul className="search-results">
                  {searchResults.map((user) => (
                    <li key={user.id}>
                      <button type="button" onClick={() => openThread(user)}>
                        @{user.username}
                      </button>
                    </li>
                  ))}
                </ul>
              )}
            </div>
          )}

          <ul className="conversation-list">
            {conversations.length === 0 && <li className="hint">No conversations yet.</li>}
            {conversations.map((c) => (
              <li key={c.otherUserId}>
                <button
                  type="button"
                  className={recipient?.id === c.otherUserId ? 'active' : ''}
                  onClick={() => openThread({ id: c.otherUserId, username: c.otherUsername })}
                >
                  <strong>@{c.otherUsername}</strong>
                  <span className="preview">
                    {c.lastMessageFromMe ? 'You: ' : ''}
                    {c.lastMessage}
                  </span>
                </button>
              </li>
            ))}
          </ul>
        </aside>

        <section className="thread">
          {recipient ? (
            <>
              <div className="thread-header">
                Chatting with <strong>@{recipient.username}</strong>
              </div>

              <div className="messages">
                {threadMessages.length === 0 && <p className="hint">No messages yet.</p>}
                {threadMessages.map((m, i) => (
                  <div key={i} className={`message ${m.kind}`}>
                    <span className="content">{m.content}</span>
                  </div>
                ))}
              </div>

              <form className="composer" onSubmit={send}>
                <input placeholder="Message" value={draft} onChange={(e) => setDraft(e.target.value)} />
                <button type="submit">Send</button>
              </form>
            </>
          ) : (
            <div className="thread-empty">
              <p className="hint">Pick a conversation, or start a new one, to begin messaging.</p>
            </div>
          )}
        </section>
      </div>
    </div>
  )
}
