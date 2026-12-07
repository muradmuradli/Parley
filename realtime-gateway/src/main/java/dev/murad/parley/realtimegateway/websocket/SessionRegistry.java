package dev.murad.parley.realtimegateway.websocket;

import org.springframework.stereotype.Component;
import org.springframework.web.socket.WebSocketSession;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * In-memory map of which user id is on which WebSocket session, local to this
 * gateway instance. Once there is more than one gateway instance, delivery will
 * need to go through Redis/Kafka to find the instance holding a given user's socket.
 */
@Component
public class SessionRegistry {

    private final Map<String, WebSocketSession> sessionsByUserId = new ConcurrentHashMap<>();

    public void register(String userId, WebSocketSession session) {
        sessionsByUserId.put(userId, session);
    }

    public void remove(String userId) {
        sessionsByUserId.remove(userId);
    }

    public WebSocketSession get(String userId) {
        return sessionsByUserId.get(userId);
    }
}
