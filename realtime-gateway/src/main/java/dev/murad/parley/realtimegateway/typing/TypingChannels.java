package dev.murad.parley.realtimegateway.typing;

/**
 * Same per-instance naming idea as DeliveryChannels - a typing signal is
 * routed to one recipient, so only the instance actually holding their socket
 * needs to hear about it. Kept as its own channel (rather than reusing
 * DeliveryChannels' own) so LocalTypingListener never has to guess whether a
 * payload on the channel is a chat delivery or a typing signal.
 */
public final class TypingChannels {

	private TypingChannels() {
	}

	public static String forInstance(String instanceId) {
		return "gateway.typing." + instanceId;
	}
}
