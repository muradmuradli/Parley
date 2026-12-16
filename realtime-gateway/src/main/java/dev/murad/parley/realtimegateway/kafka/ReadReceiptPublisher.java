package dev.murad.parley.realtimegateway.kafka;

import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

@Component
public class ReadReceiptPublisher {

    public static final String MESSAGES_READ_TOPIC = "messages.read";

    private final KafkaTemplate<String, String> kafkaTemplate;
    private final ObjectMapper objectMapper;

    public ReadReceiptPublisher(KafkaTemplate<String, String> kafkaTemplate, ObjectMapper objectMapper) {
        this.kafkaTemplate = kafkaTemplate;
        this.objectMapper = objectMapper;
    }

    public void publish(OutboundReadEvent event) {
        String payload = objectMapper.writeValueAsString(event);
        kafkaTemplate.send(MESSAGES_READ_TOPIC, event.otherUserId(), payload);
    }
}
