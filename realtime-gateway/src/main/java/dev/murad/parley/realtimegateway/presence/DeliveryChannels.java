package dev.murad.parley.realtimegateway.presence;

/**
 * Naming convention for the per-instance Redis pub/sub channel a delivery gets
 * routed over: each gateway instance subscribes only to its own.
 */
public final class DeliveryChannels {

	private DeliveryChannels() {
	}

	public static String forInstance(String instanceId) {
		return "gateway.delivery." + instanceId;
	}
}
