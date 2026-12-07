package dev.murad.parley.messageservice.kafka;

import java.time.Instant;
import java.util.UUID;

/**
 * Published once a message is persisted, for realtime-gateway to push to the
 * recipient if they're connected. Mirrors realtime-gateway's matching DeliveryEvent
 * — the "messages.delivery" topic's wire schema. Keep the two in sync until they
 * share a schema library.
 */
public record DeliveryEvent(UUID id, String senderId, String recipientId, String content, Instant sentAt) {
}
