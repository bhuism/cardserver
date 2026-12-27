package nl.appsource.cardserver.documents.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.context.annotation.Role;
import org.springframework.data.couchbase.core.convert.translation.JacksonTranslationService;
import org.springframework.data.couchbase.core.convert.translation.TranslationService;
import org.springframework.data.couchbase.repository.auditing.EnableReactiveCouchbaseAuditing;
import org.springframework.data.couchbase.repository.config.EnableReactiveCouchbaseRepositories;
import org.springframework.data.domain.ReactiveAuditorAware;
import reactor.core.publisher.Mono;

import static org.springframework.beans.factory.config.BeanDefinition.ROLE_INFRASTRUCTURE;

@Profile("!citest")
@EnableReactiveCouchbaseRepositories(basePackages = "nl.appsource.cardserver.documents.repository")
@EnableReactiveCouchbaseAuditing(auditorAwareRef = "reactiveAuditorAware")
@Role(ROLE_INFRASTRUCTURE)
@Configuration
public class CouchbaseDocumentsConfig {

    @Bean
    @ConditionalOnMissingBean(TranslationService.class)
    public TranslationService couchbaseTranslationService() {
        final ObjectMapper objectMapper = new ObjectMapper();
        objectMapper.registerModule(new JavaTimeModule());
        objectMapper.disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);

        final JacksonTranslationService translationService = new JacksonTranslationService();
        translationService.setObjectMapper(objectMapper);
        translationService.afterPropertiesSet();
        return translationService;
    }

    @Bean
    @ConditionalOnMissingBean(ReactiveAuditorAware.class)
    public ReactiveAuditorAware<String> reactiveAuditorAware() {
        return () -> Mono.just("system");
    }
}
