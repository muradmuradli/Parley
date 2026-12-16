package dev.murad.parley.messageservice.kafka;

import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

@Component
public class ReadReceiptPublisher {

	public static final String MESSAGES_READ_RECEIPT_TOPIC = "messages.read.receipt";

	private final KafkaTemplate<String, String> kafkaTemplate;
	private final ObjectMapper objectMapper;

	public ReadReceiptPublisher(KafkaTemplate<String, String> kafkaTemplate, ObjectMapper objectMapper) {
		this.kafkaTemplate = kafkaTemplate;
		this.objectMapper = objectMapper;
	}

	public void publish(ReadReceiptEvent event) {
		String payload = objectMapper.writeValueAsString(event);
		// Keyed by otherUserId (the original sender, who this receipt is for) -
		// mirrors DeliveryPublisher keying by the party who'll actually receive it.
		kafkaTemplate.send(MESSAGES_READ_RECEIPT_TOPIC, event.otherUserId(), payload);
	}
}
