package nl.appsource.cardserver.aiplayer;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.event.ContextClosedEvent;

import java.util.concurrent.CountDownLatch;

@SpringBootApplication
public class AiPlayerApplication {

    private static volatile ConfigurableApplicationContext context;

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
