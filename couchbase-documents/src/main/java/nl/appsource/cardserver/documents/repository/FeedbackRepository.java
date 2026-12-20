package nl.appsource.cardserver.documents.repository;

import nl.appsource.cardserver.documents.entity.Feedback;
import org.springframework.data.couchbase.repository.ReactiveCouchbaseRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface FeedbackRepository extends ReactiveCouchbaseRepository<Feedback, String> {
}
