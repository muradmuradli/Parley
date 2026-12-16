package dev.murad.parley.messageservice.web;

import java.time.Instant;

/**
 * One row in the signed-in user's conversation list: the other party and
 * their most recent message, for a Messenger-style "who have I talked to"
 * view instead of one flat timeline.
 */
public record ConversationView(String otherUserId, String otherUsername, String lastMessage,
		Instant lastMessageAt, boolean lastMessageFromMe, int unreadCount) {
}
