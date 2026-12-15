package dev.murad.parley.realtimegateway.presence;

import dev.murad.parley.realtimegateway.websocket.SessionRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.connection.Message;
import org.springframework.data.redis.connection.MessageListener;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

/**
 * Subscribed to the shared PresenceChannels.EVENTS channel on every instance
 * (unlike LocalDeliveryListener, which only ever hears about deliveries
 * already routed to its own instance) - a presence change is relayed here to
 * every client this instance happens to be holding a socket for, not just
 * one. The payload is forwarded as-is; it's already the exact JSON frame the
 * client expects, built once by PresenceBroadcaster.
 */
@Component
public class PresenceEventListener implements MessageListener {

	private static final Logger log = LoggerFactory.getLogger(PresenceEventListener.class);

	private final SessionRegistry sessionRegistry;

	public PresenceEventListener(SessionRegistry sessionRegistry) {
		this.sessionRegistry = sessionRegistry;
	}

	@Override
	public void onMessage(Message message, byte[] pattern) {
		String payload = new String(message.getBody(), StandardCharsets.UTF_8);
		TextMessage frame = new TextMessage(payload);
		for (WebSocketSession session : sessionRegistry.all()) {
			if (!session.isOpen()) continue;
			try {
				session.sendMessage(frame);
			} catch (IOException e) {
				log.warn("Failed to deliver presence event to sessionId={}", session.getId(), e);
			}
		}
	}
}
