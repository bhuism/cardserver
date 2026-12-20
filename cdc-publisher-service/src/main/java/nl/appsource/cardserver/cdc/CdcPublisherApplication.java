package nl.appsource.cardserver.cdc;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;

@SpringBootApplication
@EnableConfigurationProperties(CdcProperties.class)
public class CdcPublisherApplication {

    public static void main(final String[] args) {
        SpringApplication.run(CdcPublisherApplication.class, args);
    }
}
