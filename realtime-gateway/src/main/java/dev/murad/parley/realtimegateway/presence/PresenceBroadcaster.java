package dev.murad.parley.realtimegateway.presence;

import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

import java.time.Instant;

/**
 * Tells every gateway instance (via Redis pub/sub) that a user just connected
 * or disconnected, so each can relay it to its own locally-connected clients.
 * See PresenceEventListener for the other end of this.
 */
@Component
public class PresenceBroadcaster {

	private final StringRedisTemplate redisTemplate;
	private final ObjectMapper objectMapper;

	public PresenceBroadcaster(StringRedisTemplate redisTemplate, ObjectMapper objectMapper) {
		this.redisTemplate = redisTemplate;
		this.objectMapper = objectMapper;
	}

	public void publishOnline(String userId) {
		send(PresenceEvent.online(userId));
	}

	public void publishOffline(String userId, Instant lastSeenAt) {
		send(PresenceEvent.offline(userId, lastSeenAt));
	}

	private void send(PresenceEvent event) {
		String payload = objectMapper.writeValueAsString(event);
		redisTemplate.convertAndSend(PresenceChannels.EVENTS, payload);
	}
}
