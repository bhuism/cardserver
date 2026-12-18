package nl.appsource.cardserver.stream.service;

import nl.appsource.cardserver.openapi.MyServerSentEvent;
import org.reactivestreams.Publisher;

public interface RedisEventListener {

    Publisher<MyServerSentEvent<?>> redisStreams();

    default Publisher<MyServerSentEvent<?>> kafkaStreams() {
        return redisStreams();
    }

}
