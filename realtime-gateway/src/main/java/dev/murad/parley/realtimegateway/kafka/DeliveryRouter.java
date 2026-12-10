package dev.murad.parley.realtimegateway.kafka;

import dev.murad.parley.realtimegateway.presence.DeliveryChannels;
import dev.murad.parley.realtimegateway.presence.PresenceRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

/**
 * Consumes "messages.delivery" events. Kafka's consumer group hands each event
 * to exactly one gateway instance, which isn't necessarily the one holding the
 * recipient's socket - so rather than push directly, this looks up which
 * instance is in PresenceRegistry and forwards the event over Redis pub/sub to
 * that instance's own channel; LocalDeliveryListener there does the actual
 * push.
 */
@Component
public class DeliveryRouter {

	private static final Logger log = LoggerFactory.getLogger(DeliveryRouter.class);

	private final PresenceRegistry presenceRegistry;
	private final StringRedisTemplate redisTemplate;
	private final ObjectMapper objectMapper;

	public DeliveryRouter(PresenceRegistry presenceRegistry, StringRedisTemplate redisTemplate, ObjectMapper objectMapper) {
		this.presenceRegistry = presenceRegistry;
		this.redisTemplate = redisTemplate;
		this.objectMapper = objectMapper;
	}

	@KafkaListener(topics = "messages.delivery", groupId = "realtime-gateway")
	public void onMessage(String payload) {
		DeliveryEvent event = objectMapper.readValue(payload, DeliveryEvent.class);
		presenceRegistry.find(event.recipientId()).ifPresentOrElse(
				instanceId -> redisTemplate.convertAndSend(DeliveryChannels.forInstance(instanceId), payload),
				() -> log.debug("Recipient {} not connected to any instance; dropping delivery of {}",
						event.recipientId(), event.id()));
	}
}
