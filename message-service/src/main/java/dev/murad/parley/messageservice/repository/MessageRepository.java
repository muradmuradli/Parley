package dev.murad.parley.messageservice.repository;

import dev.murad.parley.messageservice.domain.Message;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public interface MessageRepository extends JpaRepository<Message, UUID> {

	// One conversation's messages, newest first, capped by pageable's page size
	// (no OFFSET - a plain List<> return type, not Page<>, so Spring Data never
	// issues the COUNT query a real Page would need). `before` is never null by
	// the time it gets here - MessageController substitutes a near-future
	// instant for "the most recent page" - because a bare "or :before is null"
	// leaves Postgres unable to infer that parameter's type and the query fails
	// outright.
	@Query("select m from Message m "
			+ "where ((m.senderId = :userId and m.recipientId = :otherUserId) "
			+ "or (m.senderId = :otherUserId and m.recipientId = :userId)) "
			+ "and m.sentAt < :before "
			+ "order by m.sentAt desc")
	List<Message> findConversationPage(@Param("userId") String userId, @Param("otherUserId") String otherUserId,
			@Param("before") Instant before, Pageable pageable);

	// One row per person the caller has exchanged messages with - their single
	// most recent message - computed by Postgres rather than loading every
	// message the caller's ever sent or received to group in memory. ROW_NUMBER
	// partitions by whichever id isn't the caller's own, so each conversation
	// contributes exactly the row where that rank is 1; the outer ORDER BY then
	// puts the most recently active conversation first.
	@Query(value = "select other_party as otherParty, content, sent_at as sentAt, sender_id as senderId "
			+ "from (select case when sender_id = :userId then recipient_id else sender_id end as other_party, "
			+ "content, sent_at, sender_id, "
			+ "row_number() over (partition by case when sender_id = :userId then recipient_id else sender_id end "
			+ "order by sent_at desc) as rn "
			+ "from messages where sender_id = :userId or recipient_id = :userId) ranked "
			+ "where rn = 1 order by sent_at desc", nativeQuery = true)
	List<LatestMessageRow> findLatestMessagePerOtherParty(@Param("userId") String userId);

	// How many of the caller's unread messages came from each other party - the
	// counterpart to the query above, for the same conversation-list summary.
	@Query(value = "select sender_id as otherParty, count(*) as unreadCount from messages "
			+ "where recipient_id = :userId and read_at is null group by sender_id", nativeQuery = true)
	List<UnreadCountRow> findUnreadCountsByOtherParty(@Param("userId") String userId);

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
