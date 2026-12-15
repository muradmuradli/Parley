package dev.murad.parley.realtimegateway.presence;

/**
 * Unlike DeliveryChannels (one channel per instance, for routing a single
 * delivery to whichever instance holds the recipient), a presence change is
 * relevant to every connected client anywhere, so there's only one channel
 * here and every instance subscribes to it.
 */
public final class PresenceChannels {

	public static final String EVENTS = "presence.events";

	private PresenceChannels() {
	}
}
