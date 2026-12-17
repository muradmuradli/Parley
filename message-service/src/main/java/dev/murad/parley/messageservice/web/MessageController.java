package dev.murad.parley.messageservice.web;

import dev.murad.parley.messageservice.domain.Message;
import dev.murad.parley.messageservice.keycloak.KeycloakUserDirectory;
import dev.murad.parley.messageservice.repository.LatestMessageRow;
import dev.murad.parley.messageservice.repository.MessageRepository;
import dev.murad.parley.messageservice.repository.UnreadCountRow;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@RestController
@RequestMapping("/api/messages")
public class MessageController {

	// A page can't be requested larger than this, regardless of what's asked
	// for - a client bug or a deliberately hostile request shouldn't be able to
	// force one query back into pulling an entire conversation at once.
	private static final int MAX_PAGE_SIZE = 100;
	private static final int DEFAULT_PAGE_SIZE = 30;

	private final MessageRepository messageRepository;
	private final KeycloakUserDirectory userDirectory;

	public MessageController(MessageRepository messageRepository, KeycloakUserDirectory userDirectory) {
		this.messageRepository = messageRepository;
		this.userDirectory = userDirectory;
	}

	// The caller's identity comes from their own validated token, not a
	// path/query parameter, so there's no way to request another user's
	// history - but which conversation, and how far back, is up to them.
	// `before` omitted means "the most recent page"; passing back the oldest
	// loaded message's sentAt asks for the page just before it.
	@GetMapping("/history")
	public HistoryPage history(@AuthenticationPrincipal Jwt jwt, @RequestParam String otherUserId,
			@RequestParam(required = false) Instant before,
			@RequestParam(defaultValue = "" + DEFAULT_PAGE_SIZE) int limit) {
		String userId = jwt.getSubject();
		int pageSize = Math.max(1, Math.min(limit, MAX_PAGE_SIZE));
		// "Most recent page" is just "before a cutoff no real message could be
		// at or past yet" - a minute of slack covers any clock skew between
		// this and the database, without the query ever binding a literal null.
		Instant effectiveBefore = before != null ? before : Instant.now().plusSeconds(60);

		// Asks for one extra row purely to learn whether another page exists
		// beyond this one, without a second round trip to count them.
		List<Message> page = messageRepository.findConversationPage(userId, otherUserId, effectiveBefore,
				PageRequest.of(0, pageSize + 1));
		boolean hasMore = page.size() > pageSize;
		List<Message> trimmed = hasMore ? page.subList(0, pageSize) : page;

		// The query orders newest-first for the LIMIT to land on the right
		// rows; reversed here so the page renders oldest-to-newest, same as
		// every other message list in this app.
		List<MessageView> ascending = new ArrayList<>(trimmed.stream().map(MessageView::from).toList());
		Collections.reverse(ascending);
		return new HistoryPage(ascending, hasMore);
	}

	// One row per person the caller has exchanged messages with, newest first -
	// each one backed by its own small aggregate query rather than grouping the
	// caller's entire history in memory, so this stays cheap no matter how long
	// any individual conversation has gotten.
	@GetMapping("/conversations")
	public List<ConversationView> conversations(@AuthenticationPrincipal Jwt jwt) {
		String userId = jwt.getSubject();
		List<LatestMessageRow> latest = messageRepository.findLatestMessagePerOtherParty(userId);
		Map<String, Long> unreadCounts = messageRepository.findUnreadCountsByOtherParty(userId).stream()
				.collect(Collectors.toMap(UnreadCountRow::getOtherParty, UnreadCountRow::getUnreadCount));

		return latest.stream()
				.map(row -> {
					String otherUserId = row.getOtherParty();
					String otherUsername = userDirectory.findById(otherUserId)
							.map(UserSummary::username)
							.orElse(otherUserId);
					int unreadCount = unreadCounts.getOrDefault(otherUserId, 0L).intValue();
					return new ConversationView(otherUserId, otherUsername, row.getContent(), row.getSentAt(),
							userId.equals(row.getSenderId()), unreadCount);
				})
				.toList(); // already newest-first - that ordering came from the query itself
	}
}
