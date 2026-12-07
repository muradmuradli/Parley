package dev.murad.parley.messageservice.kafka;

import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

@Component
public class DeliveryPublisher {

	public static final String MESSAGES_DELIVERY_TOPIC = "messages.delivery";

	private final KafkaTemplate<String, String> kafkaTemplate;
	private final ObjectMapper objectMapper;

	public DeliveryPublisher(KafkaTemplate<String, String> kafkaTemplate, ObjectMapper objectMapper) {
		this.kafkaTemplate = kafkaTemplate;
		this.objectMapper = objectMapper;
	}

	public void publish(DeliveryEvent event) {
		String payload = objectMapper.writeValueAsString(event);
		kafkaTemplate.send(MESSAGES_DELIVERY_TOPIC, event.recipientId(), payload);
	}
}
