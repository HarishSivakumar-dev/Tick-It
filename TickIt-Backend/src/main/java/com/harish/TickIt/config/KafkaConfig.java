package com.harish.TickIt.config;

import java.util.HashMap;
import java.util.Map;

import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.common.serialization.StringSerializer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.core.DefaultKafkaProducerFactory;
import org.springframework.kafka.core.ProducerFactory;
import org.springframework.kafka.support.mapping.DefaultJacksonJavaTypeMapper;
import org.springframework.kafka.support.serializer.JacksonJsonSerializer;

@Configuration
public class KafkaConfig
{
	@Bean
	public ProducerFactory<String, Object> producerFactory()
	{
		Map<String, Object> mp= new HashMap<String, Object>();
		mp.put(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG,"localhost:19092");
		
		DefaultJacksonJavaTypeMapper typeMapper= new DefaultJacksonJavaTypeMapper();
		typeMapper.setIdClassMapping(Map.of("UserCreationEvent", com.harish.TickIt.events.UserCreationEvent.class, "ProfileCreationEvent", com.harish.TickIt.events.ProfileCreationEvent.class));
		
		JacksonJsonSerializer<Object> serializer= new JacksonJsonSerializer<>();
		serializer.setTypeMapper(typeMapper);
		
		return new DefaultKafkaProducerFactory<>(mp,new StringSerializer(),serializer);
		
	}
	
	@Bean
	public org.springframework.kafka.core.KafkaTemplate<String, Object> kafkaTemplate(ProducerFactory<String,Object> pf)
	{
		return new org.springframework.kafka.core.KafkaTemplate<String, Object>(pf);
	}
}
