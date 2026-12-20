package nl.appsource.cardserver.query;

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
public class DomainQueryApplication {

    public static void main(final String[] args) {
        SpringApplication.run(DomainQueryApplication.class, args);
    }
}
