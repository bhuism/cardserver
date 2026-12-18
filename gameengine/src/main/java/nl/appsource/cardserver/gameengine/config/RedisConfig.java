package nl.appsource.cardserver.gameengine.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;

@Configuration
@Import(nl.appsource.cardserver.openapi.config.RedisConfig.class)
public class RedisConfig {
}
