package dev.murad.parley.messageservice.kafka;

import dev.murad.parley.messageservice.domain.Message;
import dev.murad.parley.messageservice.repository.MessageRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

/**
 * Consumes messages published by realtime-gateway on "messages.outbound", persists
 * them, then publishes a DeliveryEvent so the gateway can push it to the recipient
 * if they're currently connected.
 */
@Component
public class MessageIngestListener {

	private static final Logger log = LoggerFactory.getLogger(MessageIngestListener.class);

	private final MessageRepository messageRepository;
	private final DeliveryPublisher deliveryPublisher;
	private final ObjectMapper objectMapper;

	public MessageIngestListener(MessageRepository messageRepository, DeliveryPublisher deliveryPublisher,
			ObjectMapper objectMapper) {
		this.messageRepository = messageRepository;
		this.deliveryPublisher = deliveryPublisher;
		this.objectMapper = objectMapper;
	}

	@KafkaListener(topics = "messages.outbound", groupId = "message-service")
	public void onMessage(String payload) {
		InboundMessageEvent event = objectMapper.readValue(payload, InboundMessageEvent.class);
		Message message = new Message(event.id(), event.senderId(), event.recipientId(), event.content(), event.sentAt());
		messageRepository.save(message);
		deliveryPublisher.publish(
				new DeliveryEvent(event.id(), event.senderId(), event.recipientId(), event.content(), event.sentAt()));
		log.info("Persisted message {} from {} to {} and queued delivery", event.id(), event.senderId(), event.recipientId());
	}

}
