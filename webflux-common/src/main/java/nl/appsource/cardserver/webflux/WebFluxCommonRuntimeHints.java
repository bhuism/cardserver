package nl.appsource.cardserver.webflux;

import org.springframework.aot.hint.BindingReflectionHintsRegistrar;
import org.springframework.aot.hint.RuntimeHints;
import org.springframework.aot.hint.RuntimeHintsRegistrar;
import org.springframework.http.ProblemDetail;

public class WebFluxCommonRuntimeHints implements RuntimeHintsRegistrar {

    private final BindingReflectionHintsRegistrar bindingRegistrar = new BindingReflectionHintsRegistrar();

    @Override
    public void registerHints(final RuntimeHints hints, final ClassLoader classLoader) {
        hints.resources().registerPattern("static/schema/api.yaml");
        hints.resources().registerPattern("git.properties");
        bindingRegistrar.registerReflectionHints(hints.reflection(), ProblemDetail.class);
    }
}
