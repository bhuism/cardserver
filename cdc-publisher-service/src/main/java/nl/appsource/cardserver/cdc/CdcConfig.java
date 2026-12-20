package nl.appsource.cardserver.cdc;

import nl.appsource.cardserver.events.EventEnvelopeCodec;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import tools.jackson.databind.json.JsonMapper;

@Configuration
public class CdcConfig {

    @Bean
    public EventEnvelopeCodec eventEnvelopeCodec(final JsonMapper jsonMapper) {
        return new EventEnvelopeCodec(jsonMapper);
    }
}
