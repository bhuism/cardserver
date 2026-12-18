package nl.appsource.cardserver.gameengine.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;

@Deprecated
@Configuration
@Import(RedisConfig.class)
public class KafkaConfig {
}
