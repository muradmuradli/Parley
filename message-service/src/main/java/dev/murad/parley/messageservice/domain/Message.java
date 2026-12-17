package dev.murad.parley.messageservice.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

// Both indexes lead with one side of a conversation pair and end in sentAt,
// since every per-conversation query (history's cursor page, the latest-message
// and unread-count aggregates behind the conversation list) filters on exactly
// that pair and orders or compares by sentAt - a sequential scan over the whole
// table would otherwise be the only option as a user's history grows.
@Entity
@Table(name = "messages", indexes = {
		@Index(name = "idx_messages_sender_recipient_sent_at", columnList = "senderId, recipientId, sentAt"),
		@Index(name = "idx_messages_recipient_sender_sent_at", columnList = "recipientId, senderId, sentAt") })
public class Message {

	@Id
	private UUID id;

	@Column(nullable = false)
	private String senderId;

	@Column(nullable = false)
	private String recipientId;

	@Column(nullable = false)
	private String content;

	@Column(nullable = false)
	private Instant sentAt;

	// Null until the recipient's client says it's seen this message (see
	// MessageRepository.markAsRead) - set via a bulk update, not this entity, so
	// there's no setter here.
	private Instant readAt;

	protected Message() {
	}

	public Message(UUID id, String senderId, String recipientId, String content, Instant sentAt) {
		this.id = id;
		this.senderId = senderId;
		this.recipientId = recipientId;
		this.content = content;
		this.sentAt = sentAt;
	}

	public UUID getId() {
		return id;
	}

	public String getSenderId() {
		return senderId;
	}

	public String getRecipientId() {
		return recipientId;
	}

	public String getContent() {
		return content;
	}

	public Instant getSentAt() {
		return sentAt;
	}

	public Instant getReadAt() {
		return readAt;
	}

}
