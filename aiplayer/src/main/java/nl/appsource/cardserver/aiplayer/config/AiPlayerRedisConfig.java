package nl.appsource.cardserver.aiplayer.config;

import nl.appsource.cardserver.contracts.model.BoomDto;
import nl.appsource.cardserver.contracts.model.GameDto;
import nl.appsource.cardserver.contracts.model.GameEventCommand;
import nl.appsource.cardserver.contracts.model.OnlineUsersDto;
import nl.appsource.cardserver.contracts.model.PresenceDto;
import nl.appsource.cardserver.contracts.model.UserDto;
import nl.appsource.cardserver.contracts.model.UserMessageDto;
import nl.appsource.cardserver.events.EventEnvelope;
import nl.appsource.cardserver.events.EventEnvelopeCodec;
import nl.appsource.cardserver.events.GameEventCommandCodec;
import org.springframework.aot.hint.annotation.RegisterReflectionForBinding;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import tools.jackson.databind.json.JsonMapper;

@Configuration
@RegisterReflectionForBinding({
    EventEnvelope.class,
    GameDto.class,
    BoomDto.class,
    UserDto.class,
    UserMessageDto.class,
    PresenceDto.class,
    OnlineUsersDto.class,
    GameEventCommand.class
})
public class AiPlayerRedisConfig {

    @Bean
    public EventEnvelopeCodec eventEnvelopeCodec(final JsonMapper jsonMapper) {
        return new EventEnvelopeCodec(jsonMapper);
    }

    @Bean
    public GameEventCommandCodec gameEventCommandCodec(final JsonMapper jsonMapper) {
        return new GameEventCommandCodec(jsonMapper);
    }
}
