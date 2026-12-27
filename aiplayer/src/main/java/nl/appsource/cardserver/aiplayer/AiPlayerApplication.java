package nl.appsource.cardserver.aiplayer;

import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.event.ContextClosedEvent;
import org.springframework.context.event.EventListener;

import java.util.concurrent.CountDownLatch;

@Slf4j
@SpringBootApplication
public class AiPlayerApplication {

    private static volatile ConfigurableApplicationContext context;

    @EventListener(ApplicationReadyEvent.class)
    public void onApplicationReady(final ApplicationReadyEvent event) {
        final String appName = event.getApplicationContext().getEnvironment()
            .getProperty("spring.application.name", "aiplayer");
        log.info("{} startup finished", appName);
    }

    @EventListener(ContextClosedEvent.class)
    public void onContextClosed(final ContextClosedEvent event) {
        final String appName = event.getApplicationContext().getEnvironment()
            .getProperty("spring.application.name", "aiplayer");
        log.info("{} shutting down", appName);
    }

    public static boolean isRunning() {
        return context != null && context.isActive();
    }

    public static void stop() {
        if (context != null && context.isActive()) {
            context.close();
        }
    }

    public static void main(final String[] args) {
        final ConfigurableApplicationContext ctx = SpringApplication.run(AiPlayerApplication.class, args);
        context = ctx;
        final CountDownLatch latch = new CountDownLatch(1);
        ctx.addApplicationListener(event -> {
            if (event instanceof ContextClosedEvent) {
                latch.countDown();
            }
        });
        if (!ctx.isActive()) {
            latch.countDown();
        }
        try {
            latch.await();
        } catch (final InterruptedException e) {
            Thread.currentThread().interrupt();
        } finally {
            if (ctx.isActive()) {
                ctx.close();
            }
        }
    }
}
