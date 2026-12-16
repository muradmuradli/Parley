package dev.murad.parley.realtimegateway.typing;

/**
 * Pushed to one specific recipient's WebSocket when the other party in that
 * conversation starts or stops typing. Unlike PresenceEvent (relevant to
 * everyone, so it's broadcast), this only ever matters to recipientId, which
 * is why it's routed rather than fanned out - see TypingRelay.
 */
public record TypingEvent(String type, String recipientId, String fromUserId, boolean typing) {

	public static TypingEvent of(String recipientId, String fromUserId, boolean typing) {
		return new TypingEvent("typing", recipientId, fromUserId, typing);
	}
}
