package dev.murad.parley.realtimegateway.kafka;

import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

@Component
public class MessagePublisher {

    public static final String MESSAGES_OUTBOUND_TOPIC = "messages.outbound";

    private final KafkaTemplate<String, String> kafkaTemplate;
    private final ObjectMapper objectMapper;

    public MessagePublisher(KafkaTemplate<String, String> kafkaTemplate, ObjectMapper objectMapper) {
        this.kafkaTemplate = kafkaTemplate;
        this.objectMapper = objectMapper;
    }

    public void publish(OutboundMessageEvent event) {
        String payload = objectMapper.writeValueAsString(event);
        // Keyed by recipientId so all messages to one recipient land in the same
        // partition, keeping delivery order intact for whatever consumes this later.
        kafkaTemplate.send(MESSAGES_OUTBOUND_TOPIC, event.recipientId(), payload);
    }
}
