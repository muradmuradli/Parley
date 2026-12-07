package dev.murad.parley.realtimegateway.websocket;

/**
 * The JSON a client sends over the WebSocket to send a chat message:
 * {"recipientId": "...", "content": "..."}
 */
public record ChatMessageRequest(String recipientId, String content) {
}
