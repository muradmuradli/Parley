package dev.murad.parley.messageservice.kafka;

import dev.murad.parley.messageservice.repository.MessageRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

/**
 * Consumes "messages.read" events from realtime-gateway, marks the affected
 * messages read, and - only if that actually changed something - publishes a
 * receipt so the original sender can be notified if they're connected. The
 * "did anything change" check matters: a client may say "I've read up to now"
 * repeatedly (opening the thread again, a new message arriving while it's
 * already open), and most of those calls have nothing new to report.
 */
@Component
public class ReadReceiptIngestListener {

	private static final Logger log = LoggerFactory.getLogger(ReadReceiptIngestListener.class);

	private final MessageRepository messageRepository;
	private final ReadReceiptPublisher readReceiptPublisher;
	private final ObjectMapper objectMapper;

	public ReadReceiptIngestListener(MessageRepository messageRepository, ReadReceiptPublisher readReceiptPublisher,
			ObjectMapper objectMapper) {
		this.messageRepository = messageRepository;
		this.readReceiptPublisher = readReceiptPublisher;
		this.objectMapper = objectMapper;
	}

	@KafkaListener(topics = "messages.read", groupId = "message-service")
	@Transactional
	public void onMessage(String payload) {
		InboundReadEvent event = objectMapper.readValue(payload, InboundReadEvent.class);
		int updated = messageRepository.markAsRead(event.otherUserId(), event.readerId(), event.readAt());
		if (updated == 0) {
			return;
		}
		readReceiptPublisher.publish(ReadReceiptEvent.of(event.otherUserId(), event.readerId(), event.readAt()));
		log.info("Marked {} messages from {} to {} as read", updated, event.otherUserId(), event.readerId());
	}
}
