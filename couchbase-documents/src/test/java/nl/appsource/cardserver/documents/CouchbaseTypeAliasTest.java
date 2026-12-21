package nl.appsource.cardserver.documents;

import nl.appsource.cardserver.documents.entity.Boom;
import nl.appsource.cardserver.documents.entity.Feedback;
import nl.appsource.cardserver.documents.entity.Game;
import nl.appsource.cardserver.documents.entity.User;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.core.TypeInformation;
import org.springframework.data.couchbase.core.convert.MappingCouchbaseConverter;
import org.springframework.data.couchbase.core.mapping.CouchbaseDocument;
import org.springframework.data.couchbase.core.mapping.CouchbaseMappingContext;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;

class CouchbaseTypeAliasTest {

    private MappingCouchbaseConverter converter;

    @BeforeEach
    void setUp() {
        final CouchbaseMappingContext mappingContext = new CouchbaseMappingContext();
        mappingContext.setInitialEntitySet(Set.of(User.class, Game.class, Boom.class, Feedback.class));
        mappingContext.afterPropertiesSet();

        converter = new MappingCouchbaseConverter(mappingContext);
        converter.afterPropertiesSet();
    }

    @Test
    void writesAndReadsLegacyModelClassAliasForAllEntities() {
        assertRoundTripAlias(new User(), User.class, "nl.appsource.cardserver.model.User");
        assertRoundTripAlias(new Game(), Game.class, "nl.appsource.cardserver.model.Game");
        assertRoundTripAlias(new Boom(), Boom.class, "nl.appsource.cardserver.model.Boom");
        assertRoundTripAlias(new Feedback(), Feedback.class, "nl.appsource.cardserver.model.Feedback");
    }

    private <T> void assertRoundTripAlias(final T entity, final Class<T> expectedType, final String expectedAlias) {
        assertEquals(expectedAlias, converter.getTypeAlias(TypeInformation.of(expectedType)).getValue());

        final CouchbaseDocument document = new CouchbaseDocument("doc-1");
        converter.write(entity, document);

        assertEquals(expectedAlias, document.get("_class"));

        final T readBack = converter.read(expectedType, document);
        assertInstanceOf(expectedType, readBack);
    }
}
