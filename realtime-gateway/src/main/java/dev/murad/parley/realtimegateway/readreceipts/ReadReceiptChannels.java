package dev.murad.parley.realtimegateway.readreceipts;

/**
 * Same per-instance naming idea as DeliveryChannels and TypingChannels - a
 * read receipt is routed to one specific person (the original sender), so
 * only the instance actually holding their socket needs to hear about it.
 * Kept as its own channel so LocalReadReceiptListener never has to guess
 * whether a payload on the channel is a chat delivery, a typing signal, or a
 * receipt.
 */
public final class ReadReceiptChannels {

	private ReadReceiptChannels() {
	}

	public static String forInstance(String instanceId) {
		return "gateway.read-receipt." + instanceId;
	}
}
