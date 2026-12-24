package nl.appsource.cardserver.documents.repository;

import nl.appsource.cardserver.documents.entity.User;
import org.springframework.data.couchbase.repository.Query;
import org.springframework.data.couchbase.repository.ReactiveCouchbaseRepository;
import org.springframework.data.couchbase.repository.ScanConsistency;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import static com.couchbase.client.java.query.QueryScanConsistency.REQUEST_PLUS;

@Repository
@ScanConsistency(query = REQUEST_PLUS)
public interface UserRepository extends ReactiveCouchbaseRepository<User, String>, ReactiveBaseEntityRepository<User> {

    Mono<User> findByEmail(String email);

    Mono<User> findBySubject(String subject);

    @Query(value = "#{#n1ql.selectEntity} WHERE #{#n1ql.filter} AND subject = $subject", readonly = true)
    Flux<User> findAllBySubject(String subject);

    @Query(value = "#{#n1ql.selectEntity} WHERE #{#n1ql.filter} AND LOWER(email) = LOWER($email)", readonly = true)
    Flux<User> findAllByEmailIgnoreCase(String email);

    @Query(value = "SELECT meta(#{#n1ql.bucket}).id FROM #{#n1ql.bucket} WHERE #{#n1ql.filter} AND meta(#{#n1ql.bucket}).id != $userId AND ANY inv IN invites SATISFIES inv = $userId END ORDER BY updated DESC", readonly = true)
    Flux<String> findIncomingInvites(String userId);

    @Query(value = "#{#n1ql.selectEntity} WHERE #{#n1ql.filter} AND meta(#{#n1ql.bucket}).id != $userId AND (LOWER(email)=LOWER($searchString) OR LOWER(name)=LOWER($searchString) OR LOWER(displayName)=LOWER($searchString) OR meta(#{#n1ql.bucket}).id=$searchString) ORDER BY updated DESC", readonly = true)
    Flux<User> searchInvitees(String userId, String searchString);

    Mono<Boolean> existsByDisplayNameAndIdNot(String displayName, String id);

    String FRIENDS = "#{#n1ql.selectEntity} WHERE #{#n1ql.filter}"
        + " AND ARRAY_CONTAINS(invites, $userId)"
        + " AND ARRAY_CONTAINS((SELECT RAW t.invites FROM #{#n1ql.bucket} AS t USE KEYS $userId)[0], meta(#{#n1ql.bucket}).id)";

    @Query(value = FRIENDS + " ORDER BY updated DESC", readonly = true)
    Flux<User> getFriends(String userId);

    String FRIENDIDS = "SELECT meta(#{#n1ql.bucket}).id"
        + " FROM #{#n1ql.bucket}"
        + " WHERE #{#n1ql.filter}"
        + " AND ARRAY_CONTAINS(invites, $userId)"
        + " AND ARRAY_CONTAINS((SELECT RAW t.invites FROM #{#n1ql.bucket} AS t USE KEYS $userId)[0], meta(#{#n1ql.bucket}).id)";

    @Query(value = FRIENDIDS + " ORDER BY updated DESC", readonly = true)
    Flux<String> getFriendIds(String userId);
}
