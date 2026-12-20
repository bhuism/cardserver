package nl.appsource.cardserver.sse;

import nl.appsource.cardserver.security.StatelessResourceServerSecurityConfig;
import nl.appsource.cardserver.webflux.WebFluxCommonConfig;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Import;

@SpringBootApplication
@EnableConfigurationProperties(SseStreamProperties.class)
@Import({
    StatelessResourceServerSecurityConfig.class,
    WebFluxCommonConfig.class
})
public class SseStreamApplication {

    public static void main(final String[] args) {
        SpringApplication.run(SseStreamApplication.class, args);
    }
}
