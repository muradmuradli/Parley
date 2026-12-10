package dev.murad.parley.realtimegateway.config;

import dev.murad.parley.realtimegateway.presence.DeliveryChannels;
import dev.murad.parley.realtimegateway.presence.GatewayInstanceId;
import dev.murad.parley.realtimegateway.presence.LocalDeliveryListener;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.listener.ChannelTopic;
import org.springframework.data.redis.listener.RedisMessageListenerContainer;

@Configuration
public class RedisConfig {

	@Bean
	public RedisMessageListenerContainer redisMessageListenerContainer(RedisConnectionFactory connectionFactory,
			LocalDeliveryListener localDeliveryListener, GatewayInstanceId instanceId) {
		RedisMessageListenerContainer container = new RedisMessageListenerContainer();
		container.setConnectionFactory(connectionFactory);
		// Each instance only ever subscribes to its own channel - a delivery
		// routed here has already been matched to this instance by DeliveryRouter.
		container.addMessageListener(localDeliveryListener, new ChannelTopic(DeliveryChannels.forInstance(instanceId.value())));
		return container;
	}
}
