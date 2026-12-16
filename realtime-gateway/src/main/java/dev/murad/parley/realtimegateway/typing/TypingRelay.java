package dev.murad.parley.realtimegateway.typing;

import dev.murad.parley.realtimegateway.presence.PresenceRegistry;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

/**
 * Forwards a typing signal to whichever instance holds the recipient's
 * socket, the same way DeliveryRouter forwards a chat delivery - except this
 * is called directly from ChatWebSocketHandler rather than from a Kafka
 * listener, since a typing signal is never persisted or published to Kafka in
 * the first place: it's ephemeral, so there's nothing worth durably queuing.
 * If the recipient isn't connected anywhere, this is simply a no-op - unlike
 * a chat message, there's no history for a typing signal to fall back to.
 */
@Component
public class TypingRelay {

	private final PresenceRegistry presenceRegistry;
	private final StringRedisTemplate redisTemplate;
	private final ObjectMapper objectMapper;

	public TypingRelay(PresenceRegistry presenceRegistry, StringRedisTemplate redisTemplate, ObjectMapper objectMapper) {
		this.presenceRegistry = presenceRegistry;
		this.redisTemplate = redisTemplate;
		this.objectMapper = objectMapper;
	}

	public void relay(String fromUserId, String recipientId, boolean typing) {
		presenceRegistry.find(recipientId).ifPresent(instance -> {
			String payload = objectMapper.writeValueAsString(TypingEvent.of(recipientId, fromUserId, typing));
			redisTemplate.convertAndSend(TypingChannels.forInstance(instance), payload);
		});
	}
}
