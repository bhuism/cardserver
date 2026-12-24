package nl.appsource.cardserver.sse;

import nl.appsource.cardserver.events.EventEnvelopeCodec;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;

@Configuration
public class SseStreamConfig {

    @Bean
    @ConditionalOnMissingBean
    public EventEnvelopeCodec eventEnvelopeCodec(final JsonMapper jsonMapper) {
        return new EventEnvelopeCodec(jsonMapper);
    }

    @Bean
    @ConditionalOnMissingBean
    public Clock systemClock() {
        return Clock.systemUTC();
    }

    @Bean
    @ConditionalOnMissingBean
    public SseResponseHeadersWebFilter sseResponseHeadersWebFilter() {
        return new SseResponseHeadersWebFilter();
    }
}
