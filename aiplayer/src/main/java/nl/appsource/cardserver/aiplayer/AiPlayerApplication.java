package nl.appsource.cardserver.aiplayer;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.event.ContextClosedEvent;

import java.util.concurrent.CountDownLatch;

@SpringBootApplication
public class AiPlayerApplication {

    public static void main(final String[] args) {
        final ConfigurableApplicationContext context = SpringApplication.run(AiPlayerApplication.class, args);
        final CountDownLatch latch = new CountDownLatch(1);
        context.addApplicationListener(event -> {
            if (event instanceof ContextClosedEvent) {
                latch.countDown();
            }
        });
        if (!context.isActive()) {
            latch.countDown();
        }
        try {
            latch.await();
        } catch (final InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
