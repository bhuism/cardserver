package nl.appsource.cardserver.openapi.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;

@Deprecated
@Configuration
@Import(RedisConfig.class)
public class KafkaConfig {

}
