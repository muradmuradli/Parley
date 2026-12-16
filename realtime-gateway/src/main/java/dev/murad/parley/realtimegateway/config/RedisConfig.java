package dev.murad.parley.realtimegateway.config;

import dev.murad.parley.realtimegateway.presence.DeliveryChannels;
import dev.murad.parley.realtimegateway.presence.GatewayInstanceId;
import dev.murad.parley.realtimegateway.presence.LocalDeliveryListener;
import dev.murad.parley.realtimegateway.presence.PresenceChannels;
import dev.murad.parley.realtimegateway.presence.PresenceEventListener;
import dev.murad.parley.realtimegateway.readreceipts.LocalReadReceiptListener;
import dev.murad.parley.realtimegateway.readreceipts.ReadReceiptChannels;
import dev.murad.parley.realtimegateway.typing.LocalTypingListener;
import dev.murad.parley.realtimegateway.typing.TypingChannels;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.listener.ChannelTopic;
import org.springframework.data.redis.listener.RedisMessageListenerContainer;

@Configuration
public class RedisConfig {

	@Bean
	public RedisMessageListenerContainer redisMessageListenerContainer(RedisConnectionFactory connectionFactory,
			LocalDeliveryListener localDeliveryListener, PresenceEventListener presenceEventListener,
			LocalTypingListener localTypingListener, LocalReadReceiptListener localReadReceiptListener,
			GatewayInstanceId instanceId) {
		RedisMessageListenerContainer container = new RedisMessageListenerContainer();
		container.setConnectionFactory(connectionFactory);
		// Each instance only ever subscribes to its own delivery/typing/receipt
		// channel - all three are already matched to this instance before being
		// published (DeliveryRouter, TypingRelay, ReadReceiptRouter). Presence
		// events are different: every instance needs every one of them, so that
		// channel is shared rather than per-instance.
		container.addMessageListener(localDeliveryListener, new ChannelTopic(DeliveryChannels.forInstance(instanceId.value())));
		container.addMessageListener(presenceEventListener, new ChannelTopic(PresenceChannels.EVENTS));
		container.addMessageListener(localTypingListener, new ChannelTopic(TypingChannels.forInstance(instanceId.value())));
		container.addMessageListener(localReadReceiptListener, new ChannelTopic(ReadReceiptChannels.forInstance(instanceId.value())));
		return container;
	}
}
