package dev.murad.parley.realtimegateway.web;

import dev.murad.parley.realtimegateway.presence.PresenceRegistry;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * A one-shot snapshot of who, among a given set of user ids, is online right
 * now - for the client to seed its presence state with when it doesn't have
 * anything yet (e.g. on loading the conversation list). After that, changes
 * arrive live over the WebSocket as "presence" frames (see
 * ChatWebSocketHandler/PresenceBroadcaster), so the client isn't expected to
 * poll this.
 */
@RestController
public class PresenceController {

	private final PresenceRegistry presenceRegistry;

	public PresenceController(PresenceRegistry presenceRegistry) {
		this.presenceRegistry = presenceRegistry;
	}

	@GetMapping("/api/presence")
	public Map<String, PresenceSnapshot> presence(@RequestParam("userIds") String userIds) {
		Map<String, PresenceSnapshot> result = new LinkedHashMap<>();
		for (String userId : userIds.split(",")) {
			if (userId.isBlank()) continue;
			boolean online = presenceRegistry.find(userId).isPresent();
			Instant lastSeenAt = online ? null : presenceRegistry.findLastSeen(userId).orElse(null);
			result.put(userId, new PresenceSnapshot(online, lastSeenAt));
		}
		return result;
	}
}
