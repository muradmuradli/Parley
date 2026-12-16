package dev.murad.parley.messageservice.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "messages")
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
