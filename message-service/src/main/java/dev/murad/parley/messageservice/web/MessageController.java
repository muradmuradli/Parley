package dev.murad.parley.messageservice.web;

import dev.murad.parley.messageservice.repository.MessageRepository;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/messages")
public class MessageController {

	private final MessageRepository messageRepository;

	public MessageController(MessageRepository messageRepository) {
		this.messageRepository = messageRepository;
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
}
