package dev.murad.parley.realtimegateway.kafka;

import java.time.Instant;

/**
 * Consumed from "messages.read.receipt" once message-service has persisted a
 * read. Mirrors message-service's matching event type field-for-field,
 * including "type" - unlike DeliveryEvent, this is forwarded to the browser
 * exactly as received (see ReadReceiptRouter), so it needs that field itself
 * rather than relying on a shape the client would otherwise recognize as a
 * plain chat message.
 */
public record ReadReceiptEvent(String type, String otherUserId, String readerId, Instant readAt) {
}
