package dev.murad.parley.realtimegateway.kafka;

import java.time.Instant;
import java.util.UUID;

/**
 * A chat message handed off to message-service for persistence and delivery.
 * This is the shared wire schema for the "messages.outbound" Kafka topic; keep it
 * in sync with message-service's matching event type until the two services share
 * a schema library.
 */
public record OutboundMessageEvent(UUID id, String senderId, String recipientId, String content, Instant sentAt) {
}
