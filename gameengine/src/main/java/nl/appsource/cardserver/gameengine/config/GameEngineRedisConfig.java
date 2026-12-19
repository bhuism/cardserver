package nl.appsource.cardserver.gameengine.config;

import nl.appsource.cardserver.events.EventEnvelopeCodec;
import nl.appsource.cardserver.events.GameEventCommandCodec;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import tools.jackson.databind.json.JsonMapper;

@Configuration
public class GameEngineRedisConfig {

    @Bean
    public EventEnvelopeCodec eventEnvelopeCodec(final JsonMapper jsonMapper) {
        return new EventEnvelopeCodec(jsonMapper);
    }

    @Bean
    public GameEventCommandCodec gameEventCommandCodec(final JsonMapper jsonMapper) {
        return new GameEventCommandCodec(jsonMapper);
    }
}
