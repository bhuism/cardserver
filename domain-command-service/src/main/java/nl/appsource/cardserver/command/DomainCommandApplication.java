package nl.appsource.cardserver.command;

import lombok.extern.slf4j.Slf4j;
import nl.appsource.cardserver.documents.config.CouchbaseDocumentsConfig;
import nl.appsource.cardserver.security.CouchbasePlayerIdResolver;
import nl.appsource.cardserver.security.StatelessResourceServerSecurityConfig;
import nl.appsource.cardserver.webflux.WebFluxCommonConfig;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.annotation.Import;
import org.springframework.context.event.ContextClosedEvent;
import org.springframework.context.event.EventListener;

@Slf4j
@SpringBootApplication
@Import({
    StatelessResourceServerSecurityConfig.class,
    WebFluxCommonConfig.class,
    CouchbaseDocumentsConfig.class,
    CouchbasePlayerIdResolver.class
})
public class DomainCommandApplication {

    public static void main(final String[] args) {
        SpringApplication.run(DomainCommandApplication.class, args);
    }

    @EventListener(ApplicationReadyEvent.class)
    public void onApplicationReady(final ApplicationReadyEvent event) {
        final String appName = event.getApplicationContext().getEnvironment()
            .getProperty("spring.application.name", "domain-command-service");
        log.info("{} startup finished", appName);
    }

    @EventListener(ContextClosedEvent.class)
    public void onContextClosed(final ContextClosedEvent event) {
        final String appName = event.getApplicationContext().getEnvironment()
            .getProperty("spring.application.name", "domain-command-service");
        log.info("{} shutting down", appName);
    }
}
