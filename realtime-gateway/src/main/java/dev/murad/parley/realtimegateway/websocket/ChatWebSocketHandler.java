package dev.murad.parley.realtimegateway.websocket;

import dev.murad.parley.realtimegateway.kafka.MessagePublisher;
import dev.murad.parley.realtimegateway.kafka.OutboundMessageEvent;
import dev.murad.parley.realtimegateway.kafka.OutboundReadEvent;
import dev.murad.parley.realtimegateway.kafka.ReadReceiptPublisher;
import dev.murad.parley.realtimegateway.presence.GatewayInstanceId;
import dev.murad.parley.realtimegateway.presence.PresenceBroadcaster;
import dev.murad.parley.realtimegateway.presence.PresenceRegistry;
import dev.murad.parley.realtimegateway.security.JwtHandshakeInterceptor;
import dev.murad.parley.realtimegateway.typing.TypingRelay;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.ConcurrentWebSocketSessionDecorator;
import org.springframework.web.socket.handler.TextWebSocketHandler;
import tools.jackson.databind.ObjectMapper;

import java.time.Instant;
import java.util.UUID;

/**
 * Holds the WebSocket connection, tracks which user id owns it, and publishes each
 * incoming chat message to Kafka for message-service to persist and later deliver.
 * Also records this user as present on this instance (PresenceRegistry), so a
 * delivery to them routes here regardless of which gateway instance they're on.
 *
 * Sessions are registered wrapped in a ConcurrentWebSocketSessionDecorator because
 * LocalDeliveryListener can push to the same session from a Redis listener thread
 * while this handler's own thread is still using it; raw WebSocketSession isn't
 * safe for concurrent sends.
 */
@Component
public class ChatWebSocketHandler extends TextWebSocketHandler {

    private static final Logger log = LoggerFactory.getLogger(ChatWebSocketHandler.class);
    private static final int SEND_TIME_LIMIT_MS = 10_000;
    private static final int SEND_BUFFER_SIZE_LIMIT_BYTES = 512 * 1024;

    private final SessionRegistry sessionRegistry;
    private final PresenceRegistry presenceRegistry;
    private final PresenceBroadcaster presenceBroadcaster;
    private final TypingRelay typingRelay;
    private final ReadReceiptPublisher readReceiptPublisher;
    private final GatewayInstanceId instanceId;
    private final MessagePublisher messagePublisher;
    private final ObjectMapper objectMapper;

    public ChatWebSocketHandler(SessionRegistry sessionRegistry, PresenceRegistry presenceRegistry,
            PresenceBroadcaster presenceBroadcaster, TypingRelay typingRelay, ReadReceiptPublisher readReceiptPublisher,
            GatewayInstanceId instanceId, MessagePublisher messagePublisher, ObjectMapper objectMapper) {
        this.sessionRegistry = sessionRegistry;
        this.presenceRegistry = presenceRegistry;
        this.presenceBroadcaster = presenceBroadcaster;
        this.typingRelay = typingRelay;
        this.readReceiptPublisher = readReceiptPublisher;
        this.instanceId = instanceId;
        this.messagePublisher = messagePublisher;
        this.objectMapper = objectMapper;
    }

    @Override
    public void afterConnectionEstablished(WebSocketSession session) {
        String userId = userId(session);
        sessionRegistry.register(userId,
                new ConcurrentWebSocketSessionDecorator(session, SEND_TIME_LIMIT_MS, SEND_BUFFER_SIZE_LIMIT_BYTES));
        presenceRegistry.register(userId, instanceId.value());
        presenceBroadcaster.publishOnline(userId);
        log.info("WebSocket connected: userId={}, sessionId={}", userId, session.getId());
    }

    @Override
    protected void handleTextMessage(WebSocketSession session, TextMessage message) throws Exception {
        String senderId = userId(session);
        InboundFrame frame;
        try {
            frame = objectMapper.readValue(message.getPayload(), InboundFrame.class);
        } catch (Exception ex) {
            log.debug("Dropping malformed message from userId={}", senderId, ex);
            sessionRegistry.get(senderId).sendMessage(new TextMessage("{\"error\":\"expected JSON {recipientId, content}\"}"));
            return;
        }

        if (frame.isTypingSignal()) {
            typingRelay.relay(senderId, frame.recipientId(), Boolean.TRUE.equals(frame.isTyping()));
            return;
        }

        if (frame.isReadSignal()) {
            readReceiptPublisher.publish(new OutboundReadEvent(senderId, frame.otherUserId(), Instant.now()));
            return;
        }

        OutboundMessageEvent event = new OutboundMessageEvent(
                UUID.randomUUID(), senderId, frame.recipientId(), frame.content(), Instant.now());
        messagePublisher.publish(event);
    }

    @Override
    public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
        String userId = userId(session);
        sessionRegistry.remove(userId, session.getId());
        // Only announce "offline" if this was genuinely the last instance holding
        // them - otherwise a reconnect to another instance that already raced
        // ahead of this close would get spuriously overwritten back to offline.
        if (presenceRegistry.remove(userId, instanceId.value())) {
            Instant lastSeenAt = Instant.now();
            presenceRegistry.recordLastSeen(userId, lastSeenAt);
            presenceBroadcaster.publishOffline(userId, lastSeenAt);
        }
        log.info("WebSocket closed: userId={}, sessionId={}, status={}", userId, session.getId(), status);
    }

    private String userId(WebSocketSession session) {
        return (String) session.getAttributes().get(JwtHandshakeInterceptor.USER_ID_ATTRIBUTE);
    }
}
