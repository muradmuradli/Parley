package dev.murad.parley.messageservice.repository;

import dev.murad.parley.messageservice.domain.Message;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public interface MessageRepository extends JpaRepository<Message, UUID> {

	// Both sides of userId: history for a user is everything they sent or received.
	List<Message> findBySenderIdOrRecipientIdOrderBySentAtAsc(String senderId, String recipientId);

	// A bulk update rather than loading each Message and setting a field on it:
	// "mark everything from this sender to me as read" can touch an entire
	// conversation's worth of rows at once, and there's no other reason to pull
	// them into memory first. Only ever moves readAt forward (IS NULL), so a
	// stale or out-of-order "read" signal can't un-read something already marked
	// read by a later one. Returns how many rows actually changed, so the caller
	// can skip sending a receipt when there was nothing new to report.
	@Modifying
	@Query("update Message m set m.readAt = :readAt "
			+ "where m.senderId = :senderId and m.recipientId = :recipientId and m.readAt is null")
	int markAsRead(@Param("senderId") String senderId, @Param("recipientId") String recipientId,
			@Param("readAt") Instant readAt);
}
