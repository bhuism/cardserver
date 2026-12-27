package nl.appsource.cardserver.webflux;

import org.junit.jupiter.api.Test;
import org.springframework.aot.hint.RuntimeHints;
import org.springframework.aot.hint.predicate.RuntimeHintsPredicates;
import org.springframework.http.ProblemDetail;

import static org.assertj.core.api.Assertions.assertThat;

class WebFluxCommonRuntimeHintsTest {

    @Test
    void registersExpectedResourcesAndReflectionHints() {
        final RuntimeHints hints = new RuntimeHints();
        new WebFluxCommonRuntimeHints().registerHints(hints, getClass().getClassLoader());

        assertThat(RuntimeHintsPredicates.resource().forResource("static/schema/api.yaml")).accepts(hints);
        assertThat(RuntimeHintsPredicates.resource().forResource("git.properties")).accepts(hints);
        assertThat(RuntimeHintsPredicates.reflection().onType(ProblemDetail.class)).accepts(hints);
    }
}
