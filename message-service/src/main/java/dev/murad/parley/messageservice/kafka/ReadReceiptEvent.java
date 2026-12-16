package dev.murad.parley.messageservice.kafka;

import java.time.Instant;

/**
 * Published on "messages.read.receipt" once a read is actually persisted, so
 * realtime-gateway can push it to otherUserId (the original sender) if
 * they're connected. Carries its own "type" field, unlike DeliveryEvent,
 * because this same payload is forwarded verbatim all the way to the
 * browser's WebSocket (see realtime-gateway's matching event type and
 * ReadReceiptRouter) and a plain chat delivery has no field in common with it
 * for the client to tell them apart by otherwise.
 */
public record ReadReceiptEvent(String type, String otherUserId, String readerId, Instant readAt) {

	public static ReadReceiptEvent of(String otherUserId, String readerId, Instant readAt) {
		return new ReadReceiptEvent("read", otherUserId, readerId, readAt);
	}
}
