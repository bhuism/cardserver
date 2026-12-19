package nl.appsource.cardserver.sse;

import nl.appsource.cardserver.events.EventEnvelope;
import reactor.core.publisher.Flux;

public interface StreamEventSource {

    Flux<EventEnvelope<?>> streamEvents(String lastEventId);
}
