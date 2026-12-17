package dev.murad.parley.messageservice.repository;

import java.time.Instant;

/**
 * One row of MessageRepository.findLatestMessagePerOtherParty - a native-query
 * projection, so the getter names must match the query's column aliases exactly.
 */
public interface LatestMessageRow {

	String getOtherParty();

	String getContent();

	Instant getSentAt();

	String getSenderId();
}
