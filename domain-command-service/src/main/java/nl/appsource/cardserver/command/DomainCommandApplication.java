package nl.appsource.cardserver.command;

import nl.appsource.cardserver.documents.config.CouchbaseDocumentsConfig;
import nl.appsource.cardserver.security.StatelessResourceServerSecurityConfig;
import nl.appsource.cardserver.webflux.WebFluxCommonConfig;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Import;

@SpringBootApplication
@Import({
    StatelessResourceServerSecurityConfig.class,
    WebFluxCommonConfig.class,
    CouchbaseDocumentsConfig.class
})
public class DomainCommandApplication {

    public static void main(final String[] args) {
        SpringApplication.run(DomainCommandApplication.class, args);
    }
}
