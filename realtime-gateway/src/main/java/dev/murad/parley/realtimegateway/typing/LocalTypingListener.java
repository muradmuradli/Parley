package dev.murad.parley.realtimegateway.typing;

import dev.murad.parley.realtimegateway.websocket.SessionRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.connection.Message;
import org.springframework.data.redis.connection.MessageListener;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

/**
 * Subscribed to this instance's own typing channel (see TypingChannels):
 * TypingRelay forwards a signal here once it's established this is the
 * instance holding the recipient's socket, mirroring
 * presence.LocalDeliveryListener.
 */
@Component
public class LocalTypingListener implements MessageListener {

	private static final Logger log = LoggerFactory.getLogger(LocalTypingListener.class);

	private final SessionRegistry sessionRegistry;
	private final ObjectMapper objectMapper;

	public LocalTypingListener(SessionRegistry sessionRegistry, ObjectMapper objectMapper) {
		this.sessionRegistry = sessionRegistry;
		this.objectMapper = objectMapper;
	}

	@Override
	public void onMessage(Message message, byte[] pattern) {
		String payload = new String(message.getBody(), StandardCharsets.UTF_8);
		TypingEvent event = objectMapper.readValue(payload, TypingEvent.class);
		WebSocketSession session = sessionRegistry.get(event.recipientId());
		if (session == null || !session.isOpen()) {
			// The recipient disconnected from this instance between TypingRelay's
			// presence lookup and this message arriving - same narrow race as
			// LocalDeliveryListener's, and just as harmless to drop here.
			return;
		}

		try {
			session.sendMessage(new TextMessage(payload));
		} catch (IOException e) {
			log.warn("Failed to deliver typing signal to recipient {}", event.recipientId(), e);
		}
	}
}
