package dev.murad.parley.realtimegateway.kafka;

import java.time.Instant;

/**
 * A "read" signal handed off to message-service to persist, published on
 * "messages.read". Mirrors message-service's matching InboundReadEvent; keep
 * the two in sync until they share a schema library.
 */
public record OutboundReadEvent(String readerId, String otherUserId, Instant readAt) {
}
