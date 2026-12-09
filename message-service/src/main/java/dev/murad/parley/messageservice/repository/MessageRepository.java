package dev.murad.parley.messageservice.repository;

import dev.murad.parley.messageservice.domain.Message;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface MessageRepository extends JpaRepository<Message, UUID> {

	// Both sides of userId: history for a user is everything they sent or received.
	List<Message> findBySenderIdOrRecipientIdOrderBySentAtAsc(String senderId, String recipientId);
}
