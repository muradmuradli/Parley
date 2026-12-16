package dev.murad.parley.realtimegateway.websocket;

/**
 * The one shape every inbound WebSocket frame deserializes into, before
 * branching on "type" - a plain chat send (the original, still-unchanged
 * wire format: {recipientId, content}, no "type" field at all) and a typing
 * signal ({type: "typing", recipientId, isTyping}) are just different subsets
 * of the same fields, so there's no need to peek at the JSON twice or guess
 * its shape up front.
 */
public record InboundFrame(String type, String recipientId, String content, Boolean isTyping) {

	public boolean isTypingSignal() {
		return "typing".equals(type);
	}
}
