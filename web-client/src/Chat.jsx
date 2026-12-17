import { useCallback, useEffect, useLayoutEffect, useRef, useState } from 'react'
import { fetchConversations, fetchHistory, fetchPresence, GATEWAY_WS_URL, searchUsers } from './api'

// How many messages a single history page holds - matched to message-service's
// own default, just so a page visibly worth scrolling for is what "load
// earlier" actually loads, not a token-sized sliver of it.
const HISTORY_PAGE_SIZE = 30

// How long to wait after the last keystroke before telling the recipient
// we've stopped typing, and (while still typing) the longest to go without
// re-sending "still typing" - a heartbeat, not a one-shot ping, so a long
// uninterrupted typing burst doesn't look indistinguishable from silence to
// the receiving side's own safety-net timeout (see recipientTypingAt above).
const TYPING_STOP_DELAY_MS = 3000
const TYPING_HEARTBEAT_MS = 2000

// sessionStorage, same as App.jsx's own session key - scoped per tab, and
// cleared there on logout/forced sign-out, so a thread left open by one
// account never reopens itself under a different one signed into the same tab.
const OPEN_THREAD_KEY = 'parley_open_thread'

function loadStoredRecipient() {
  try {
    const raw = sessionStorage.getItem(OPEN_THREAD_KEY)
    return raw ? JSON.parse(raw) : null
  } catch {
    return null
  }
}

const AVATAR_TONES = [
  { background: 'var(--pl-accent)', color: 'var(--pl-accent-foreground)' },
  { background: 'var(--pl-secondary)', color: 'var(--pl-secondary-foreground)' },
  { background: 'var(--pl-primary-tint)', color: 'var(--pl-primary)' },
  { background: 'var(--pl-muted)', color: 'var(--pl-muted-foreground)' },
]

function toneForUsername(username) {
  let hash = 0
  for (let i = 0; i < username.length; i++) hash = (hash * 31 + username.charCodeAt(i)) >>> 0
  return AVATAR_TONES[hash % AVATAR_TONES.length]
}

// online is undefined when presence for this user hasn't loaded yet - the dot
// is left off entirely rather than guessing.
function Avatar({ username, size = 'md', online }) {
  return (
    <span className={`avatar avatar-${size}`} style={toneForUsername(username)} aria-hidden="true">
      {username.charAt(0).toUpperCase()}
      {online !== undefined && (
        <span className={`avatar-status ${online ? 'avatar-status-online' : 'avatar-status-offline'}`} />
      )}
    </span>
  )
}

function formatTime(iso) {
  try {
    return new Date(iso).toLocaleTimeString([], { hour: 'numeric', minute: '2-digit' })
  } catch {
    return ''
  }
}

// A point-in-time estimate, not a ticking clock - it's computed once when the
// thread header renders and won't update itself if you leave the tab open and
// idle, the same way formatTime's absolute times don't either.
function formatLastSeen(iso) {
  const then = new Date(iso).getTime()
  if (Number.isNaN(then)) return null
  const minutes = Math.floor((Date.now() - then) / 60_000)
  if (minutes < 1) return 'just now'
  if (minutes < 60) return `${minutes}m ago`
  const hours = Math.floor(minutes / 60)
  if (hours < 24) return `${hours}h ago`
  const days = Math.floor(hours / 24)
  if (days < 7) return `${days}d ago`
  return new Date(iso).toLocaleDateString()
}

const STATUS_LABELS = {
  connecting: 'Connecting…',
  connected: 'Connected',
  reconnecting: 'Reconnecting…',
  error: 'Connection error',
}

function ConnectionStatus({ status }) {
  return (
    <div className="connection-status">
      <span className={`status-dot status-${status}`} aria-hidden="true" />
      {STATUS_LABELS[status] ?? status}
    </div>
  )
}

function SearchIcon(props) {
  return (
    <svg viewBox="0 0 24 24" width="16" height="16" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round" {...props}>
      <circle cx="11" cy="11" r="7" />
      <path d="m21 21-4.3-4.3" />
    </svg>
  )
}

function PencilIcon(props) {
  return (
    <svg viewBox="0 0 24 24" width="18" height="18" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round" {...props}>
      <path d="M12 20h9" />
      <path d="M16.5 3.5a2.1 2.1 0 0 1 3 3L7 19l-4 1 1-4Z" />
    </svg>
  )
}

function SendIcon(props) {
  return (
    <svg viewBox="0 0 24 24" width="18" height="18" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round" {...props}>
      <path d="M12 19V5" />
      <path d="m5 12 7-7 7 7" />
    </svg>
  )
}

function CloseIcon(props) {
  return (
    <svg viewBox="0 0 24 24" width="14" height="14" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round" {...props}>
      <path d="M18 6 6 18" />
      <path d="M6 6l12 12" />
    </svg>
  )
}

function BackIcon(props) {
  return (
    <svg viewBox="0 0 24 24" width="18" height="18" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round" {...props}>
      <path d="m15 18-6-6 6-6" />
    </svg>
  )
}

export default function Chat({ session, onLogout }) {
  const [conversations, setConversations] = useState([])
  const [recipient, setRecipient] = useState(loadStoredRecipient) // { id, username } | null - the open thread
  const [showSearch, setShowSearch] = useState(false)
  const [searchQuery, setSearchQuery] = useState('')
  const [searchResults, setSearchResults] = useState([])
  const [draft, setDraft] = useState('')
  // otherUserId -> that conversation's loaded messages, oldest-first - scoped
  // per thread rather than one flat list, since only one conversation's worth
  // is ever fetched or paged at a time now.
  const [messagesByThread, setMessagesByThread] = useState({})
  // otherUserId -> { loaded, loading, loadingMore, hasMore } - tracks each
  // conversation's own pagination independently, so switching threads knows
  // whether to fetch a first page and whether "load earlier" still applies.
  const [historyState, setHistoryState] = useState({})
  const [errors, setErrors] = useState([])
  const [status, setStatus] = useState('connecting')
  const [presence, setPresence] = useState({}) // userId -> online boolean
  // Timestamp of the last "typing" ping received from the open recipient, or
  // null if they're not typing - a timestamp rather than a plain boolean so a
  // repeated ping (see TYPING_HEARTBEAT_MS below) always changes this value
  // and re-arms the safety-net timeout effect below, even though the visible
  // state ("are they typing") hasn't changed.
  const [recipientTypingAt, setRecipientTypingAt] = useState(null)
  // otherUserId -> ISO timestamp: "they've read everything I sent up to this
  // time" - seeded from history's per-message readAt, then kept current by
  // live "read" frames (see onmessage below).
  const [readReceipts, setReadReceipts] = useState({})
  const socketRef = useRef(null)
  const searchInputRef = useRef(null)
  const recipientRef = useRef(null) // mirrors `recipient`, for the WS onmessage closure below
  const conversationsRef = useRef([]) // mirrors `conversations`, for the same closure - see notifyNewMessage below
  const typingActiveRef = useRef(false) // have we told the recipient we're typing, with no "stopped" sent since
  const typingSentAtRef = useRef(0)
  const typingStopTimerRef = useRef(null)
  const messagesContainerRef = useRef(null) // the scrollable .messages div, for the scroll-position effect below
  // Set of otherUserIds whose first history page has already been requested -
  // a ref, not state, purely to dedupe that one request per conversation per
  // session without itself triggering a re-render.
  const requestedHistoryRef = useRef(new Set())
  // Set just before "load earlier" prepends older messages, to the scroll
  // container's height at that moment - see the scroll-position effect below.
  const pendingScrollAdjustRef = useRef(null)

  useEffect(() => {
    fetchConversations(session.accessToken)
      .then(setConversations)
      .catch((err) => setErrors((prev) => [...prev, err.message]))
  }, [session.accessToken])

  useEffect(() => {
    conversationsRef.current = conversations
  }, [conversations])

  // Asks once per session, not on every mount of some unrelated effect - if
  // the person's already said no, repeating the browser's own prompt would
  // just be noise, and if they've already said yes there's nothing to ask.
  useEffect(() => {
    if (typeof Notification !== 'undefined' && Notification.permission === 'default') {
      Notification.requestPermission()
    }
  }, [])

  // Seeds presence for everyone in the sidebar once the list is known - and
  // again whenever it changes, since a brand new conversation partner's status
  // isn't something a REST snapshot from before they existed could have had.
  // Merged into, not replacing, state: a live "presence" frame over the socket
  // (below) may well have arrived first and shouldn't be reverted by this.
  useEffect(() => {
    const ids = conversations.map((c) => c.otherUserId)
    if (recipient && !ids.includes(recipient.id)) ids.push(recipient.id)
    if (ids.length === 0) return
    fetchPresence(session.accessToken, ids)
      .then((result) => setPresence((prev) => ({ ...prev, ...result })))
      .catch(() => {})
  }, [conversations, recipient, session.accessToken])

  // Keeps recipientRef in step with `recipient` for the WS effect below, whose
  // closure is otherwise fixed at whatever `recipient` was when it first ran
  // (its own dependency array is just `[session.accessToken]`, since a socket
  // has no reason to reconnect just because the open thread changed). Also
  // resets typing state on every switch: stale "they're typing" from whoever
  // we just navigated away from shouldn't bleed into the new thread, and if
  // we were ourselves mid-typing-burst to the old recipient, they deserve a
  // "stopped" rather than being left thinking we're still typing forever.
  // Persists the open thread itself, so a reload lands back in the same
  // conversation instead of the empty "who would you like to talk to" state.
  useEffect(() => {
    recipientRef.current = recipient
    setRecipientTypingAt(null)
    if (recipient) {
      sessionStorage.setItem(OPEN_THREAD_KEY, JSON.stringify(recipient))
    } else {
      sessionStorage.removeItem(OPEN_THREAD_KEY)
    }
    return () => {
      clearTimeout(typingStopTimerRef.current)
      if (typingActiveRef.current && recipient && socketRef.current?.readyState === WebSocket.OPEN) {
        socketRef.current.send(JSON.stringify({ type: 'typing', recipientId: recipient.id, isTyping: false }))
      }
      typingActiveRef.current = false
    }
  }, [recipient])

  // Safety net: if whoever's typing to us disconnects uncleanly (closed tab,
  // dropped network) before their own inactivity timer gets to send "stopped",
  // this clears the indicator on its own rather than leaving it stuck forever.
  // Rearmed by every heartbeat ping (see TYPING_HEARTBEAT_MS in the composer's
  // onChange below), not just the first one, so it never fires while they're
  // still genuinely typing.
  useEffect(() => {
    if (recipientTypingAt === null) return undefined
    const timer = setTimeout(() => setRecipientTypingAt(null), 5000)
    return () => clearTimeout(timer)
  }, [recipientTypingAt])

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

  // Fetches one page of a single conversation's history - the most recent one
  // if `before` is omitted, otherwise the page just older than it. Merged
  // rather than replacing that thread's array outright, so a live message
  // that arrives over the socket before this resolves isn't wiped out, and
  // deduped by id against what's already there, since a message already
  // delivered live during that same race would otherwise come back again
  // from history and render twice.
  const loadHistory = useCallback((otherUserId, before) => {
    setHistoryState((prev) => ({
      ...prev,
      [otherUserId]: { ...prev[otherUserId], loading: !before, loadingMore: Boolean(before), hasMore: true },
    }))
    fetchHistory(session.accessToken, otherUserId, { before, limit: HISTORY_PAGE_SIZE })
      .then(({ messages: page, hasMore }) => {
        const fetched = page.map((m) => ({ kind: m.senderId === session.userId ? 'sent' : 'received', ...m }))
        setMessagesByThread((prev) => {
          const existing = prev[otherUserId] ?? []
          const existingIds = new Set(existing.map((m) => m.id).filter(Boolean))
          const newOnes = fetched.filter((m) => !existingIds.has(m.id))
          return { ...prev, [otherUserId]: [...newOnes, ...existing] }
        })
        setHistoryState((prev) => ({ ...prev, [otherUserId]: { loaded: true, loading: false, loadingMore: false, hasMore } }))

        // Seeds "they've read up to" for this conversation from the page's own
        // readAt - the newest one, since reads only ever move forward. Merged
        // by taking the later of the two timestamps (ISO strings compare
        // lexicographically the same as chronologically), so a live "read"
        // frame that arrived before this resolved doesn't get reverted by an
        // older snapshot.
        setReadReceipts((prev) => {
          let latest = prev[otherUserId]
          for (const m of page) {
            if (m.senderId !== session.userId || !m.readAt) continue
            if (!latest || m.readAt > latest) latest = m.readAt
          }
          return latest === prev[otherUserId] ? prev : { ...prev, [otherUserId]: latest }
        })
      })
      .catch((err) => {
        setErrors((prev) => [...prev, err.message])
        setHistoryState((prev) => ({ ...prev, [otherUserId]: { ...prev[otherUserId], loading: false, loadingMore: false } }))
      })
  }, [session.accessToken, session.userId])

  // Loads the first page of whichever thread was just opened - once per
  // conversation per session; after that, live WebSocket events are what keep
  // it current, the same way conversations and presence are each fetched once
  // and then only ever updated live.
  useEffect(() => {
    if (!recipient || requestedHistoryRef.current.has(recipient.id)) return
    requestedHistoryRef.current.add(recipient.id)
    loadHistory(recipient.id)
  }, [recipient, loadHistory])

  function loadOlderMessages(otherUserId) {
    const oldest = messagesByThread[otherUserId]?.[0]
    if (!oldest || historyState[otherUserId]?.loadingMore) return
    if (messagesContainerRef.current) {
      pendingScrollAdjustRef.current = messagesContainerRef.current.scrollHeight
    }
    loadHistory(otherUserId, oldest.sentAt)
  }

  // Jumps to the bottom whenever the open thread changes or gains a message -
  // a fresh thread or a new arrival should always land on the latest message,
  // not wherever the browser's default scroll position happens to be. "Load
  // earlier" is the one exception: it grows the thread from the top, so
  // jumping to the bottom there would undo the very thing it was asked to do -
  // the scroll offset is preserved instead, using the height captured just
  // before the prepend in loadOlderMessages above.
  const openThreadMessages = recipient ? messagesByThread[recipient.id] : undefined
  useLayoutEffect(() => {
    const container = messagesContainerRef.current
    if (!container) return
    if (pendingScrollAdjustRef.current !== null) {
      container.scrollTop += container.scrollHeight - pendingScrollAdjustRef.current
      pendingScrollAdjustRef.current = null
    } else {
      container.scrollTop = container.scrollHeight
    }
  }, [recipient?.id, openThreadMessages])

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
        // Covers both a restored thread (the socket wasn't open yet when the
        // persisted recipient was first set, so openThread's own read signal
        // never got sent) and a reconnect after a drop while a thread stayed
        // open - either way, there's no reason to wait for the user to do
        // anything before catching the other party up on what's been read.
        if (recipientRef.current) {
          sendReadReceipt(recipientRef.current.id)
        }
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
        if (payload.type === 'presence') {
          setPresence((prev) => ({
            ...prev,
            [payload.userId]: { online: payload.online, lastSeenAt: payload.lastSeenAt ?? null },
          }))
          return
        }
        if (payload.type === 'typing') {
          if (recipientRef.current && payload.fromUserId === recipientRef.current.id) {
            setRecipientTypingAt(payload.typing ? Date.now() : null)
          }
          return
        }
        if (payload.type === 'read') {
          setReadReceipts((prev) => {
            if (prev[payload.readerId] && prev[payload.readerId] >= payload.readAt) return prev
            return { ...prev, [payload.readerId]: payload.readAt }
          })
          return
        }
        if (payload.error) {
          setErrors((prev) => [...prev, payload.error])
          return
        }
        if (recipientRef.current && payload.senderId === recipientRef.current.id) {
          setRecipientTypingAt(null)
          // The thread this just arrived in is already open, so it's seen the
          // instant it shows up - no need to wait for the user to do anything.
          sendReadReceipt(payload.senderId)
        }
        setMessagesByThread((prev) => ({
          ...prev,
          [payload.senderId]: [...(prev[payload.senderId] ?? []), { kind: 'received', ...payload }],
        }))
        notifyNewMessage(payload.senderId, payload.content)

        let knownSender = true
        setConversations((prev) => {
          const existing = prev.find((c) => c.otherUserId === payload.senderId)
          knownSender = Boolean(existing)
          if (!existing) return prev
          // Already read if this arrived in the thread that's currently open - the
          // read receipt for it was just sent above - so don't count it as unread.
          const isOpenThread = recipientRef.current?.id === payload.senderId
          const rest = prev.filter((c) => c.otherUserId !== payload.senderId)
          return [
            {
              ...existing,
              lastMessage: payload.content,
              lastMessageAt: payload.sentAt,
              lastMessageFromMe: false,
              unreadCount: isOpenThread ? 0 : existing.unreadCount + 1,
            },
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
    setMessagesByThread((prev) => ({
      ...prev,
      [recipient.id]: [
        ...(prev[recipient.id] ?? []),
        { kind: 'sent', senderId: session.userId, recipientId: recipient.id, content: draft, sentAt },
      ],
    }))
    setConversations((prev) => {
      const rest = prev.filter((c) => c.otherUserId !== recipient.id)
      return [
        {
          otherUserId: recipient.id,
          otherUsername: recipient.username,
          lastMessage: draft,
          lastMessageAt: sentAt,
          lastMessageFromMe: true,
          unreadCount: 0,
        },
        ...rest,
      ]
    })
    setDraft('')
    stopTyping()
  }

  // Called on every composer keystroke. Sends "typing" at most once per
  // TYPING_HEARTBEAT_MS while a burst is ongoing, and (re)starts a
  // TYPING_STOP_DELAY_MS timer that sends "stopped" once the user pauses.
  function notifyTyping() {
    if (!recipient || socketRef.current?.readyState !== WebSocket.OPEN) return
    const now = Date.now()
    if (!typingActiveRef.current || now - typingSentAtRef.current > TYPING_HEARTBEAT_MS) {
      socketRef.current.send(JSON.stringify({ type: 'typing', recipientId: recipient.id, isTyping: true }))
      typingActiveRef.current = true
      typingSentAtRef.current = now
    }
    clearTimeout(typingStopTimerRef.current)
    typingStopTimerRef.current = setTimeout(stopTyping, TYPING_STOP_DELAY_MS)
  }

  function stopTyping() {
    clearTimeout(typingStopTimerRef.current)
    if (typingActiveRef.current && recipient && socketRef.current?.readyState === WebSocket.OPEN) {
      socketRef.current.send(JSON.stringify({ type: 'typing', recipientId: recipient.id, isTyping: false }))
    }
    typingActiveRef.current = false
  }

  function handleComposerKeyDown(event) {
    if (event.key === 'Enter' && !event.shiftKey) {
      event.preventDefault()
      send(event)
    }
  }

  // Tells otherUserId's sender that we've read everything they've sent us, up
  // to now. Takes the id explicitly rather than reading `recipient` itself, so
  // it's safe to call from the WS effect's onmessage closure above without
  // worrying about which render's `recipient` that closure happened to capture.
  function sendReadReceipt(otherUserId) {
    if (!otherUserId || socketRef.current?.readyState !== WebSocket.OPEN) return
    socketRef.current.send(JSON.stringify({ type: 'read', otherUserId }))
  }

  // Only for a message that'd otherwise go unnoticed - the tab isn't even
  // visible, so no amount of UI state in it would have shown this to anyone.
  // Looks the sender's username up at click time, not when the notification
  // was created, since a stranger's name may only resolve after the "unknown
  // sender" re-fetch above completes - by the time someone actually clicks a
  // notification, that's almost certainly already happened.
  function notifyNewMessage(senderId, content) {
    if (typeof Notification === 'undefined' || Notification.permission !== 'granted') return
    if (document.visibilityState === 'visible') return

    const sender = conversationsRef.current.find((c) => c.otherUserId === senderId)
    const notification = new Notification(sender ? `@${sender.otherUsername}` : 'New message', {
      body: content,
      tag: senderId, // collapses into one notification per sender, instead of piling up
    })
    notification.onclick = () => {
      window.focus()
      const latest = conversationsRef.current.find((c) => c.otherUserId === senderId)
      openThread({ id: senderId, username: latest ? latest.otherUsername : senderId })
      notification.close()
    }
  }

  function openThread(user) {
    setRecipient(user)
    setShowSearch(false)
    setSearchQuery('')
    setSearchResults([])
    sendReadReceipt(user.id)
    // Optimistic: the read receipt was just sent above, so there's no reason to
    // wait for the round trip through message-service before clearing the badge.
    setConversations((prev) => prev.map((c) => (c.otherUserId === user.id ? { ...c, unreadCount: 0 } : c)))
  }

  function revealSearch() {
    setShowSearch(true)
    setTimeout(() => searchInputRef.current?.focus(), 0)
  }

  function dismissError(index) {
    setErrors((prev) => prev.filter((_, i) => i !== index))
  }

  const threadMessages = recipient ? messagesByThread[recipient.id] ?? [] : []
  const recipientTyping = recipientTypingAt !== null
  // WhatsApp-style: "Seen" marks only the most recent sent message, not every
  // bubble up to it - showing it on each would just be noise once the other
  // party has read the whole thread.
  const lastSentMessageIndex = (() => {
    for (let i = threadMessages.length - 1; i >= 0; i--) {
      if (threadMessages[i].kind === 'sent') return i
    }
    return -1
  })()
  const lastSentSeenAt = recipient ? readReceipts[recipient.id] : null
  const lastSentIsSeen =
    lastSentMessageIndex !== -1 && lastSentSeenAt && threadMessages[lastSentMessageIndex].sentAt <= lastSentSeenAt

  return (
    <div className="chat-screen">
      {errors.length > 0 && (
        <div className="errors">
          {errors.map((text, i) => (
            <div key={i} className="error-banner">
              <span>{text}</span>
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
            <a className="brand" href="/">
              <svg viewBox="0 0 32 32" fill="none" className="brand-mark" aria-hidden="true">
                <path
                  d="M5 7.5A4.5 4.5 0 0 1 9.5 3h13A4.5 4.5 0 0 1 27 7.5v9a4.5 4.5 0 0 1-4.5 4.5H15l-6.75 5.25A1.5 1.5 0 0 1 5.85 25.3L5 21.5V7.5Z"
                  fill="currentColor"
                />
                <path d="M10 9.5h12M10 14h8" stroke="var(--pl-primary-foreground)" strokeWidth="2" strokeLinecap="round" />
              </svg>
              <span className="brand-name">parley</span>
            </a>
            <button type="button" className="icon-button" onClick={revealSearch} aria-label="Start a new conversation">
              <PencilIcon />
            </button>
          </div>

          <div className="search-row">
            <label className="search-field">
              <SearchIcon className="search-field-icon" />
              <input
                ref={searchInputRef}
                type="search"
                placeholder="Find by @username"
                value={searchQuery}
                onChange={(e) => {
                  setShowSearch(true)
                  setSearchQuery(e.target.value)
                }}
                onFocus={() => setShowSearch(true)}
              />
              {searchQuery && (
                <button
                  type="button"
                  className="search-clear"
                  aria-label="Clear search"
                  onClick={() => {
                    setSearchQuery('')
                    setShowSearch(false)
                  }}
                >
                  <CloseIcon />
                </button>
              )}
            </label>
          </div>

          {showSearch && searchQuery.trim() && (
            <div className="search-results">
              {searchResults.length > 0 ? (
                <ul>
                  {searchResults.map((user) => (
                    <li key={user.id}>
                      <button type="button" onClick={() => openThread(user)}>
                        <Avatar username={user.username} size="sm" />
                        <span className="username">@{user.username}</span>
                      </button>
                    </li>
                  ))}
                </ul>
              ) : (
                <p className="hint">No one found by that username.</p>
              )}
            </div>
          )}

          <div className="sidebar-list-header">
            <h2>Messages</h2>
            {conversations.length > 0 && <span className="count">{conversations.length}</span>}
          </div>

          <ul className="conversation-list">
            {conversations.length === 0 ? (
              <li className="empty-state">
                <p className="eyebrow">No conversations yet</p>
                <p className="hint">Search for someone by username. Every good conversation starts with hello.</p>
              </li>
            ) : (
              conversations.map((c) => (
                <li key={c.otherUserId}>
                  <button
                    type="button"
                    className={recipient?.id === c.otherUserId ? 'active' : ''}
                    onClick={() => openThread({ id: c.otherUserId, username: c.otherUsername })}
                  >
                    <Avatar username={c.otherUsername} online={presence[c.otherUserId]?.online} />
                    <span className="conversation-text">
                      <span className="username">@{c.otherUsername}</span>
                      <span className={`preview ${c.unreadCount > 0 ? 'unread' : ''}`}>
                        {c.lastMessageFromMe ? 'You: ' : ''}
                        {c.lastMessage}
                      </span>
                    </span>
                    <span className="conversation-meta">
                      <span className="timestamp">{formatTime(c.lastMessageAt)}</span>
                      {c.unreadCount > 0 && <span className="unread-badge">{c.unreadCount}</span>}
                    </span>
                  </button>
                </li>
              ))
            )}
          </ul>

          <div className="sidebar-footer">
            <Avatar username={session.username ?? session.userId} />
            <span className="conversation-text">
              <span className="username">@{session.username ?? session.userId}</span>
              <span className="preview">Your account</span>
            </span>
            <button type="button" onClick={onLogout}>
              Sign out
            </button>
          </div>
        </aside>

        <section className={`thread ${recipient ? '' : 'hidden-on-mobile'}`}>
          {recipient ? (
            <>
              <div className="thread-header">
                <button type="button" className="icon-button back-button" onClick={() => setRecipient(null)} aria-label="Back to conversations">
                  <BackIcon />
                </button>
                <Avatar username={recipient.username} size="lg" online={presence[recipient.id]?.online} />
                <div className="thread-header-text">
                  <h2>@{recipient.username}</h2>
                  {recipientTyping ? (
                    <p className="hint typing-hint">
                      <span className="typing-dots">
                        <span />
                        <span />
                        <span />
                      </span>
                      typing
                    </p>
                  ) : !presence[recipient.id]?.online && presence[recipient.id]?.lastSeenAt ? (
                    <p className="hint">Last seen {formatLastSeen(presence[recipient.id].lastSeenAt)}</p>
                  ) : (
                    <p className="hint">Direct message</p>
                  )}
                </div>
                <ConnectionStatus status={status} />
              </div>

              <div className="messages" ref={messagesContainerRef}>
                {threadMessages.length === 0 ? (
                  <div className="thread-empty-state">
                    <Avatar username={recipient.username} size="lg" online={presence[recipient.id]?.online} />
                    <p className="eyebrow">A fresh conversation</p>
                    <h3>Say hello to @{recipient.username}.</h3>
                    <p className="hint">No history, no expectations. Just a small blank page for the two of you.</p>
                  </div>
                ) : (
                  <>
                    {historyState[recipient.id]?.hasMore && (
                      <button
                        type="button"
                        className="load-earlier"
                        onClick={() => loadOlderMessages(recipient.id)}
                        disabled={historyState[recipient.id]?.loadingMore}
                      >
                        {historyState[recipient.id]?.loadingMore ? 'Loading…' : 'Load earlier messages'}
                      </button>
                    )}
                    {threadMessages.map((m, i) => (
                      <div key={m.id ?? m.sentAt} className={`message-row ${m.kind}`}>
                        <div className="message-group">
                          <div className={`message ${m.kind}`}>{m.content}</div>
                          <div className="message-meta">
                            {formatTime(m.sentAt)}
                            {i === lastSentMessageIndex && lastSentIsSeen && <span className="seen-indicator">Seen</span>}
                          </div>
                        </div>
                      </div>
                    ))}
                  </>
                )}
              </div>

              <form className="composer" onSubmit={send}>
                <textarea
                  rows={1}
                  placeholder={`Message @${recipient.username}`}
                  value={draft}
                  onChange={(e) => {
                    setDraft(e.target.value)
                    notifyTyping()
                  }}
                  onKeyDown={handleComposerKeyDown}
                />
                <button type="submit" className="icon-button primary" disabled={!draft.trim()} aria-label="Send message">
                  <SendIcon />
                </button>
              </form>
            </>
          ) : (
            <div className="thread-placeholder">
              <span className="placeholder-ring placeholder-ring-outer" aria-hidden="true" />
              <span className="placeholder-ring placeholder-ring-inner" aria-hidden="true" />
              <div className="placeholder-content">
                <p className="eyebrow">A quieter kind of messenger</p>
                <h2>
                  Who would you like
                  <br />
                  to talk to?
                </h2>
                <p className="hint">Find someone by username and start a direct conversation. Nothing else to distract you.</p>
                <button type="button" onClick={revealSearch}>
                  <SearchIcon /> Find someone
                </button>
              </div>
            </div>
          )}
        </section>
      </div>
    </div>
  )
}
