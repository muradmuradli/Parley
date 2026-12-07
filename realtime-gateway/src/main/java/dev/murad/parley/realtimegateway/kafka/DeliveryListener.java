package dev.murad.parley.realtimegateway.kafka;

import dev.murad.parley.realtimegateway.websocket.SessionRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;

/**
 * Consumes "messages.delivery" events and pushes them to the recipient's WebSocket
 * if they're connected to this gateway instance. With more than one instance, a
 * recipient connected elsewhere won't receive this — that needs routing through
 * Redis (see SessionRegistry) and isn't built yet.
 */
@Component
public class DeliveryListener {

	private static final Logger log = LoggerFactory.getLogger(DeliveryListener.class);

	private final SessionRegistry sessionRegistry;
	private final ObjectMapper objectMapper;

	public DeliveryListener(SessionRegistry sessionRegistry, ObjectMapper objectMapper) {
		this.sessionRegistry = sessionRegistry;
		this.objectMapper = objectMapper;
	}

	@KafkaListener(topics = "messages.delivery", groupId = "realtime-gateway")
	public void onMessage(String payload) {
		DeliveryEvent event = objectMapper.readValue(payload, DeliveryEvent.class);
		WebSocketSession session = sessionRegistry.get(event.recipientId());
		if (session == null || !session.isOpen()) {
			log.debug("Recipient {} not connected to this gateway instance; dropping delivery of {}",
					event.recipientId(), event.id());
			return;
		}

		try {
			session.sendMessage(new TextMessage(objectMapper.writeValueAsString(event)));
		} catch (IOException e) {
			log.warn("Failed to deliver message {} to recipient {}", event.id(), event.recipientId(), e);
		}
	}
}
