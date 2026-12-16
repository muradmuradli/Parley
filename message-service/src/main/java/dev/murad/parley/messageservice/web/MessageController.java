package dev.murad.parley.messageservice.web;

import dev.murad.parley.messageservice.domain.Message;
import dev.murad.parley.messageservice.keycloak.KeycloakUserDirectory;
import dev.murad.parley.messageservice.repository.MessageRepository;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/messages")
public class MessageController {

	private final MessageRepository messageRepository;
	private final KeycloakUserDirectory userDirectory;

	public MessageController(MessageRepository messageRepository, KeycloakUserDirectory userDirectory) {
		this.messageRepository = messageRepository;
		this.userDirectory = userDirectory;
	}

	// The caller's identity comes from their own validated token, not a path/query
	// parameter, so there's no way to request another user's history.
	@GetMapping("/history")
	public List<MessageView> history(@AuthenticationPrincipal Jwt jwt) {
		String userId = jwt.getSubject();
		return messageRepository.findBySenderIdOrRecipientIdOrderBySentAtAsc(userId, userId).stream()
				.map(MessageView::from)
				.toList();
	}

	// One row per person the caller has exchanged messages with, newest first -
	// derived from history rather than stored separately, since the full set of
	// messages is small enough at this scale to group in memory on each request.
	@GetMapping("/conversations")
	public List<ConversationView> conversations(@AuthenticationPrincipal Jwt jwt) {
		String userId = jwt.getSubject();
		List<Message> messages = messageRepository.findBySenderIdOrRecipientIdOrderBySentAtAsc(userId, userId);

		// Ascending order means the last write per key ends up being that
		// conversation's most recent message.
		Map<String, Message> lastMessageByOtherParty = new LinkedHashMap<>();
		Map<String, Integer> unreadCountByOtherParty = new HashMap<>();
		for (Message message : messages) {
			String otherParty = message.getSenderId().equals(userId) ? message.getRecipientId() : message.getSenderId();
			lastMessageByOtherParty.put(otherParty, message);
			if (message.getRecipientId().equals(userId) && message.getReadAt() == null) {
				unreadCountByOtherParty.merge(otherParty, 1, Integer::sum);
			}
		}

		return lastMessageByOtherParty.entrySet().stream()
				.map(entry -> {
					String otherUserId = entry.getKey();
					Message last = entry.getValue();
					String otherUsername = userDirectory.findById(otherUserId)
							.map(UserSummary::username)
							.orElse(otherUserId);
					int unreadCount = unreadCountByOtherParty.getOrDefault(otherUserId, 0);
					return new ConversationView(otherUserId, otherUsername, last.getContent(), last.getSentAt(),
							last.getSenderId().equals(userId), unreadCount);
				})
				.sorted(Comparator.comparing(ConversationView::lastMessageAt).reversed())
				.toList();
	}
}
