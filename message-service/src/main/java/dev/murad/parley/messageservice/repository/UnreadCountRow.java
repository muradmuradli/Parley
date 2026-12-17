package dev.murad.parley.messageservice.repository;

/**
 * One row of MessageRepository.findUnreadCountsByOtherParty - a native-query
 * projection, so the getter names must match the query's column aliases exactly.
 */
public interface UnreadCountRow {

	String getOtherParty();

	long getUnreadCount();
}
