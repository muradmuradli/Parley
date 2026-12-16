package dev.murad.parley.realtimegateway.web;

import java.time.Instant;

/**
 * One entry of the one-shot presence snapshot (see PresenceController).
 * lastSeenAt is only ever populated when online is false - there's nothing to
 * report for someone currently connected.
 */
public record PresenceSnapshot(boolean online, Instant lastSeenAt) {
}
