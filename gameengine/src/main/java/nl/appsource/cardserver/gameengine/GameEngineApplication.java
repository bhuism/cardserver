package nl.appsource.cardserver.gameengine;

import lombok.extern.slf4j.Slf4j;
import nl.appsource.cardserver.documents.config.CouchbaseDocumentsConfig;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.annotation.Import;
import org.springframework.context.event.ContextClosedEvent;
import org.springframework.context.event.EventListener;

@Slf4j
@SpringBootApplication
@Import(CouchbaseDocumentsConfig.class)
public class GameEngineApplication {

    public static void main(final String[] args) {
        SpringApplication.run(GameEngineApplication.class, args);
    }

    @EventListener(ApplicationReadyEvent.class)
    public void onApplicationReady(final ApplicationReadyEvent event) {
        final String appName = event.getApplicationContext().getEnvironment()
            .getProperty("spring.application.name", "gameengine");
        log.info("{} startup finished", appName);
    }

    @EventListener(ContextClosedEvent.class)
    public void onContextClosed(final ContextClosedEvent event) {
        final String appName = event.getApplicationContext().getEnvironment()
            .getProperty("spring.application.name", "gameengine");
        log.info("{} shutting down", appName);
    }
}
