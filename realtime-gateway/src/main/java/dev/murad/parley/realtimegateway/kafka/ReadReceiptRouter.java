package dev.murad.parley.realtimegateway.kafka;

import dev.murad.parley.realtimegateway.presence.PresenceRegistry;
import dev.murad.parley.realtimegateway.readreceipts.ReadReceiptChannels;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

/**
 * Consumes "messages.read.receipt" events, the read-receipt counterpart to
 * DeliveryRouter. Looks up which instance holds otherUserId's (the original
 * sender's) socket in PresenceRegistry and forwards the event there;
 * LocalReadReceiptListener does the actual push.
 */
@Component
public class ReadReceiptRouter {

	private static final Logger log = LoggerFactory.getLogger(ReadReceiptRouter.class);

	private final PresenceRegistry presenceRegistry;
	private final StringRedisTemplate redisTemplate;
	private final ObjectMapper objectMapper;

	public ReadReceiptRouter(PresenceRegistry presenceRegistry, StringRedisTemplate redisTemplate, ObjectMapper objectMapper) {
		this.presenceRegistry = presenceRegistry;
		this.redisTemplate = redisTemplate;
		this.objectMapper = objectMapper;
	}

	@KafkaListener(topics = "messages.read.receipt", groupId = "realtime-gateway")
	public void onMessage(String payload) {
		ReadReceiptEvent event = objectMapper.readValue(payload, ReadReceiptEvent.class);
		presenceRegistry.find(event.otherUserId()).ifPresentOrElse(
				instanceId -> redisTemplate.convertAndSend(ReadReceiptChannels.forInstance(instanceId), payload),
				() -> log.debug("{} not connected to any instance; dropping read receipt from {}",
						event.otherUserId(), event.readerId()));
	}
}
