package dev.murad.parley.messageservice.kafka;

import java.time.Instant;

/**
 * Published by realtime-gateway on "messages.read" when a client says it's
 * read everything otherUserId has sent it, up to readAt. Mirrors
 * realtime-gateway's matching event type; keep the two in sync until they
 * share a schema library.
 */
public record InboundReadEvent(String readerId, String otherUserId, Instant readAt) {
}
