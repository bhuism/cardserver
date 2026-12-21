package nl.appsource.cardserver.documents;

import nl.appsource.cardserver.documents.entity.User;
import nl.appsource.cardserver.documents.repository.UserLookup;
import nl.appsource.cardserver.documents.repository.UserRepository;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class UserLookupTest {

    @Test
    void prefersLegacyDocumentIdOverSubjectDuplicateWhenMatchingBySubject() {
        final UserRepository userRepository = mock(UserRepository.class);

        final User subDoc = new User();
        subDoc.setId("kc-sub-1");
        subDoc.setSubject("kc-sub-1");
        subDoc.setCreated(Instant.parse("2026-01-02T00:00:00Z"));

        final User legacyDoc = new User();
        legacyDoc.setId("firebase-doc-1");
        legacyDoc.setSubject("kc-sub-1");
        legacyDoc.setCreated(Instant.parse("2025-01-01T00:00:00Z"));

        when(userRepository.findAllBySubject("kc-sub-1")).thenReturn(Flux.just(subDoc, legacyDoc));

        StepVerifier.create(UserLookup.findCanonicalUser(userRepository, "kc-sub-1", "alice@example.com", "kc-sub-1"))
            .assertNext(user -> assertEquals("firebase-doc-1", user.getId()))
            .verifyComplete();

        verify(userRepository, never()).findAllByEmailIgnoreCase(anyString());
        verify(userRepository, never()).findById(anyString());
    }

    @Test
    void checksEmailIgnoreCaseBeforeFallbackId() {
        final UserRepository userRepository = mock(UserRepository.class);

        final User legacyDoc = new User();
        legacyDoc.setId("firebase-doc-2");
        legacyDoc.setEmail("Alice@Example.com");

        final User subDoc = new User();
        subDoc.setId("kc-sub-2");

        when(userRepository.findAllBySubject("kc-sub-2")).thenReturn(Flux.empty());
        when(userRepository.findAllByEmailIgnoreCase("alice@example.com")).thenReturn(Flux.just(legacyDoc));
        when(userRepository.findById("kc-sub-2")).thenReturn(Mono.just(subDoc));

        StepVerifier.create(UserLookup.findCanonicalUser(userRepository, "kc-sub-2", "alice@example.com", "kc-sub-2"))
            .assertNext(user -> assertEquals("firebase-doc-2", user.getId()))
            .verifyComplete();

        verify(userRepository, never()).findById(anyString());
    }

    @Test
    void selectCanonicalUsersBySubjectPrefersLegacyDocumentIdRegardlessOfOrder() {
        final User legacyDoc = new User();
        legacyDoc.setId("firebase-doc-3");
        legacyDoc.setSubject("kc-sub-3");

        final User subDoc = new User();
        subDoc.setId("kc-sub-3");
        subDoc.setSubject("kc-sub-3");

        final Map<String, User> forward = UserLookup.selectCanonicalUsersBySubject(List.of(legacyDoc, subDoc));
        final Map<String, User> reverse = UserLookup.selectCanonicalUsersBySubject(List.of(subDoc, legacyDoc));

        assertEquals("firebase-doc-3", forward.get("kc-sub-3").getId());
        assertEquals("firebase-doc-3", reverse.get("kc-sub-3").getId());
    }
}
