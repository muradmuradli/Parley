package dev.murad.parley.messageservice.web;

import dev.murad.parley.messageservice.domain.Message;

import java.time.Instant;
import java.util.UUID;

/**
 * The shape returned by the history endpoint. Matches realtime-gateway's
 * DeliveryEvent field-for-field (plus readAt, which a live DeliveryEvent never
 * carries, since a message is never already-read the instant it arrives) so
 * the client can render both the same way.
 */
public record MessageView(UUID id, String senderId, String recipientId, String content, Instant sentAt,
		Instant readAt) {

	public static MessageView from(Message message) {
		return new MessageView(message.getId(), message.getSenderId(), message.getRecipientId(),
				message.getContent(), message.getSentAt(), message.getReadAt());
	}
}
