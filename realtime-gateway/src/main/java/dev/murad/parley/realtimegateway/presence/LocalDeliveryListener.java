package dev.murad.parley.realtimegateway.presence;

import dev.murad.parley.realtimegateway.kafka.DeliveryEvent;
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
 * Subscribed to this instance's own Redis channel (see DeliveryChannels):
 * DeliveryRouter forwards a delivery here once it's established this is the
 * instance holding the recipient's socket, so by the time a message arrives
 * here it's safe to assume the socket is local.
 */
@Component
public class LocalDeliveryListener implements MessageListener {

	private static final Logger log = LoggerFactory.getLogger(LocalDeliveryListener.class);

	private final SessionRegistry sessionRegistry;
	private final ObjectMapper objectMapper;

	public LocalDeliveryListener(SessionRegistry sessionRegistry, ObjectMapper objectMapper) {
		this.sessionRegistry = sessionRegistry;
		this.objectMapper = objectMapper;
	}

	@Override
	public void onMessage(Message message, byte[] pattern) {
		String payload = new String(message.getBody(), StandardCharsets.UTF_8);
		DeliveryEvent event = objectMapper.readValue(payload, DeliveryEvent.class);
		WebSocketSession session = sessionRegistry.get(event.recipientId());
		if (session == null || !session.isOpen()) {
			// The user disconnected from this instance between DeliveryRouter's
			// presence lookup and this message arriving - a narrow but real race.
			log.debug("Recipient {} no longer connected to this instance; dropping delivery of {}",
					event.recipientId(), event.id());
			return;
		}

		try {
			session.sendMessage(new TextMessage(payload));
		} catch (IOException e) {
			log.warn("Failed to deliver message {} to recipient {}", event.id(), event.recipientId(), e);
		}
	}
}
