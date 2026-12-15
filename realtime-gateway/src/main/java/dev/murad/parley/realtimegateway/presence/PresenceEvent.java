package dev.murad.parley.realtimegateway.presence;

/**
 * Pushed to every connected client over the WebSocket whenever a user connects
 * or disconnects anywhere in the cluster (see PresenceBroadcaster), so the
 * client can keep an online dot next to that user's avatar up to date without
 * polling. The "type" field is what lets a client tell this apart from a plain
 * chat DeliveryEvent frame, which carries no such field.
 */
public record PresenceEvent(String type, String userId, boolean online) {

	public static PresenceEvent of(String userId, boolean online) {
		return new PresenceEvent("presence", userId, online);
	}
}
