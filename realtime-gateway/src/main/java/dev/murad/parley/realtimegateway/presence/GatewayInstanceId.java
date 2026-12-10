package dev.murad.parley.realtimegateway.presence;

import org.springframework.stereotype.Component;

import java.util.UUID;

/**
 * A random id generated once per JVM, used to tell gateway instances apart in
 * Redis so a delivery can be routed to the one actually holding a recipient's
 * socket, rather than whichever instance happened to consume the Kafka event.
 */
@Component
public class GatewayInstanceId {

	private final String value = UUID.randomUUID().toString();

	public String value() {
		return value;
	}
}
