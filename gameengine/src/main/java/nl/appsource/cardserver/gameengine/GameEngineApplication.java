package nl.appsource.cardserver.gameengine;

import nl.appsource.cardserver.documents.config.CouchbaseDocumentsConfig;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Import;

@SpringBootApplication
@Import(CouchbaseDocumentsConfig.class)
public class GameEngineApplication {

    public static void main(final String[] args) {
        SpringApplication.run(GameEngineApplication.class, args);
    }
}
