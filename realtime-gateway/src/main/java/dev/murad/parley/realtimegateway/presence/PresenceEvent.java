package dev.murad.parley.realtimegateway.presence;

import java.time.Instant;

/**
 * Pushed to every connected client over the WebSocket whenever a user connects
 * or disconnects anywhere in the cluster (see PresenceBroadcaster), so the
 * client can keep an online dot next to that user's avatar up to date without
 * polling. The "type" field is what lets a client tell this apart from a plain
 * chat DeliveryEvent frame, which carries no such field. lastSeenAt is only
 * ever set alongside online=false - there's nothing to report when someone
 * just connected.
 */
public record PresenceEvent(String type, String userId, boolean online, Instant lastSeenAt) {

	public static PresenceEvent online(String userId) {
		return new PresenceEvent("presence", userId, true, null);
	}

	public static PresenceEvent offline(String userId, Instant lastSeenAt) {
		return new PresenceEvent("presence", userId, false, lastSeenAt);
	}
}
