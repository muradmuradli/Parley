package dev.murad.parley.realtimegateway.readreceipts;

import dev.murad.parley.realtimegateway.kafka.ReadReceiptEvent;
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
 * Subscribed to this instance's own read-receipt channel (see
 * ReadReceiptChannels): ReadReceiptRouter forwards a receipt here once it's
 * established this is the instance holding otherUserId's (the original
 * sender's) socket, mirroring presence.LocalDeliveryListener and
 * typing.LocalTypingListener.
 */
@Component
public class LocalReadReceiptListener implements MessageListener {

	private static final Logger log = LoggerFactory.getLogger(LocalReadReceiptListener.class);

	private final SessionRegistry sessionRegistry;
	private final ObjectMapper objectMapper;

	public LocalReadReceiptListener(SessionRegistry sessionRegistry, ObjectMapper objectMapper) {
		this.sessionRegistry = sessionRegistry;
		this.objectMapper = objectMapper;
	}

	@Override
	public void onMessage(Message message, byte[] pattern) {
		String payload = new String(message.getBody(), StandardCharsets.UTF_8);
		ReadReceiptEvent event = objectMapper.readValue(payload, ReadReceiptEvent.class);
		WebSocketSession session = sessionRegistry.get(event.otherUserId());
		if (session == null || !session.isOpen()) {
			// The original sender disconnected from this instance between
			// ReadReceiptRouter's presence lookup and this message arriving - same
			// narrow race as LocalDeliveryListener's, and just as harmless to drop.
			return;
		}

		try {
			session.sendMessage(new TextMessage(payload));
		} catch (IOException e) {
			log.warn("Failed to deliver read receipt to {}", event.otherUserId(), e);
		}
	}
}
