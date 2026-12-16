package dev.murad.parley.realtimegateway.presence;

import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * Redis-backed record of which gateway instance currently holds each user's
 * WebSocket, shared across all instances - the cross-instance counterpart to
 * SessionRegistry, which only knows about sockets on this one. DeliveryRouter
 * reads this to route a delivery to the right instance.
 */
@Component
public class PresenceRegistry {

	private static final String KEY_PREFIX = "presence:";
	private static final String LAST_SEEN_PREFIX = "presence:last-seen:";

	// Only deletes the key if it still names this instance: a close() callback
	// racing a reconnect that already moved the user to another instance must
	// not erase that newer registration. Needs the Lua script because a plain
	// get-then-delete from the client isn't atomic.
	private static final DefaultRedisScript<Long> DELETE_IF_MATCH = new DefaultRedisScript<>(
			"if redis.call('get', KEYS[1]) == ARGV[1] then return redis.call('del', KEYS[1]) else return 0 end",
			Long.class);

	private final StringRedisTemplate redisTemplate;

	public PresenceRegistry(StringRedisTemplate redisTemplate) {
		this.redisTemplate = redisTemplate;
	}

	public void register(String userId, String instanceId) {
		redisTemplate.opsForValue().set(KEY_PREFIX + userId, instanceId);
	}

	// Returns whether this call actually deleted the key, so a caller that only
	// wants to react to a genuine removal (e.g. broadcasting "now offline") can
	// tell that apart from a no-op caused by the race described above.
	public boolean remove(String userId, String instanceId) {
		Long deleted = redisTemplate.execute(DELETE_IF_MATCH, List.of(KEY_PREFIX + userId), instanceId);
		return deleted != null && deleted == 1L;
	}

	public Optional<String> find(String userId) {
		return Optional.ofNullable(redisTemplate.opsForValue().get(KEY_PREFIX + userId));
	}

	// Recorded whenever remove() above genuinely takes someone offline (not on
	// every disconnect - a reconnect-elsewhere shouldn't overwrite a newer
	// "online" with a stale "last seen"). No expiry: a user who's never
	// reconnected should still show when they were last seen, however long ago.
	public void recordLastSeen(String userId, Instant at) {
		redisTemplate.opsForValue().set(LAST_SEEN_PREFIX + userId, at.toString());
	}

	public Optional<Instant> findLastSeen(String userId) {
		return Optional.ofNullable(redisTemplate.opsForValue().get(LAST_SEEN_PREFIX + userId)).map(Instant::parse);
	}
}
