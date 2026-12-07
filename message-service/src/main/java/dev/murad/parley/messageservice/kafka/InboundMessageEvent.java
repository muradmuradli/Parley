package dev.murad.parley.messageservice.kafka;

import java.time.Instant;
import java.util.UUID;

/**
 * Mirrors realtime-gateway's OutboundMessageEvent — the "messages.outbound" topic's
 * wire schema. Keep the two in sync until they share a schema library.
 */
public record InboundMessageEvent(UUID id, String senderId, String recipientId, String content, Instant sentAt) {
}
