package dev.murad.parley.realtimegateway.kafka;

import java.time.Instant;
import java.util.UUID;

/**
 * A message ready to push to its recipient, consumed from the "messages.delivery"
 * topic once message-service has persisted it. Mirrors message-service's matching
 * DeliveryEvent; keep the two in sync until they share a schema library.
 */
public record DeliveryEvent(UUID id, String senderId, String recipientId, String content, Instant sentAt) {
}
