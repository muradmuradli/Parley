package dev.murad.parley.realtimegateway.websocket;

import org.springframework.stereotype.Component;
import org.springframework.web.socket.WebSocketSession;

import java.util.Collection;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * In-memory map of which user id is on which WebSocket session, local to this
 * gateway instance only. Finding which instance a user is on at all is
 * PresenceRegistry's job (Redis-backed, shared across instances); this is only
 * consulted once a delivery has already been routed to the right one.
 */
@Component
public class SessionRegistry {

    private final Map<String, WebSocketSession> sessionsByUserId = new ConcurrentHashMap<>();

    public void register(String userId, WebSocketSession session) {
        sessionsByUserId.put(userId, session);
    }

    // Takes the sessionId being closed and only removes the mapping if it's still the
    // one registered for this user - otherwise a late close for an old/duplicate
    // connection (e.g. React StrictMode's double-mount in dev) could wipe out a
    // newer, still-open session's registration.
    public void remove(String userId, String sessionId) {
        sessionsByUserId.computeIfPresent(userId, (key, current) -> current.getId().equals(sessionId) ? null : current);
    }

    public WebSocketSession get(String userId) {
        return sessionsByUserId.get(userId);
    }

    // For presence broadcast fan-out (PresenceEventListener), which has no single
    // recipient and needs to reach everyone connected to this instance.
    public Collection<WebSocketSession> all() {
        return sessionsByUserId.values();
    }
}
