package nl.appsource.cardserver.documents.repository;

import nl.appsource.cardserver.documents.entity.User;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.Map;

public final class UserLookup {

    private UserLookup() {
    }

    public static Mono<User> findCanonicalUser(
        final UserRepository userRepository,
        final String subject,
        final String email,
        final String fallbackId
    ) {
        final Mono<User> bySubject = (subject != null && !subject.isBlank())
            ? selectPreferredUser(userRepository.findAllBySubject(subject), subject)
            : Mono.empty();

        return bySubject
            .switchIfEmpty(Mono.defer(() -> (email != null && !email.isBlank())
                ? selectPreferredUser(userRepository.findAllByEmailIgnoreCase(email), subject)
                : Mono.empty()))
            .switchIfEmpty(Mono.defer(() -> (fallbackId != null && !fallbackId.isBlank())
                ? userRepository.findById(fallbackId)
                : Mono.empty()));
    }

    public static Mono<User> selectPreferredUser(final Flux<User> candidates, final String subject) {
        if (candidates == null) {
            return Mono.empty();
        }
        return candidates
            .filter(user -> user.getId() != null && !user.getId().isBlank())
            .reduce((first, second) -> preferUser(first, second, subject));
    }

    public static Map<String, User> selectCanonicalUsersBySubject(final Iterable<User> users) {
        final Map<String, User> canonicalBySubject = new LinkedHashMap<>();
        for (final User user : users) {
            if (user == null || user.getId() == null || user.getId().isBlank()
                || user.getSubject() == null || user.getSubject().isBlank()) {
                continue;
            }
            canonicalBySubject.merge(
                user.getSubject(),
                user,
                (existing, candidate) -> preferUser(existing, candidate, user.getSubject())
            );
        }
        return canonicalBySubject;
    }

    static User preferUser(final User first, final User second, final String subject) {
        return userPreferenceComparator(subject).compare(first, second) <= 0 ? first : second;
    }

    private static Comparator<User> userPreferenceComparator(final String subject) {
        return Comparator
            .comparing((User user) -> subject != null && subject.equals(user.getId()))
            .thenComparing(User::getCreated, Comparator.nullsLast(Comparator.naturalOrder()))
            .thenComparing(User::getId, Comparator.nullsLast(Comparator.naturalOrder()));
    }
}
