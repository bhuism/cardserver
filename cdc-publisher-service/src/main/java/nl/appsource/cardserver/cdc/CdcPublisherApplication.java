package nl.appsource.cardserver.cdc;

import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.event.ContextClosedEvent;
import org.springframework.context.event.EventListener;

@Slf4j
@SpringBootApplication
@EnableConfigurationProperties(CdcProperties.class)
public class CdcPublisherApplication {

    public static void main(final String[] args) {
        SpringApplication.run(CdcPublisherApplication.class, args);
    }

    @EventListener(ApplicationReadyEvent.class)
    public void onApplicationReady(final ApplicationReadyEvent event) {
        final String appName = event.getApplicationContext().getEnvironment()
            .getProperty("spring.application.name", "cdc-publisher-service");
        log.info("{} startup finished", appName);
    }

    @EventListener(ContextClosedEvent.class)
    public void onContextClosed(final ContextClosedEvent event) {
        final String appName = event.getApplicationContext().getEnvironment()
            .getProperty("spring.application.name", "cdc-publisher-service");
        log.info("{} shutting down", appName);
    }
}
