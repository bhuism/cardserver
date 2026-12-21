package nl.appsource.cardserver.documents.entity;

import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.ToString;
import nl.appsource.cardserver.contracts.model.AiRisc;
import nl.appsource.cardserver.contracts.model.GameVariant;
import nl.appsource.cardserver.contracts.model.ScreenOrientation;
import nl.appsource.cardserver.contracts.model.Theme;
import org.springframework.data.annotation.TypeAlias;
import org.springframework.data.couchbase.core.index.CompositeQueryIndex;
import org.springframework.data.couchbase.core.index.QueryIndexed;
import org.springframework.data.couchbase.core.mapping.Document;
import org.springframework.data.couchbase.core.mapping.Field;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

@Document
@TypeAlias("nl.appsource.cardserver.model.User")
@CompositeQueryIndex(fields = {"email", "updated DESC"})
@CompositeQueryIndex(fields = {"name", "updated DESC"})
@CompositeQueryIndex(fields = {"displayName", "updated DESC"})
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@ToString
public class User extends BaseEntity {

    @Field
    @QueryIndexed
    private String subject;

    @Field
    @NotEmpty
    @QueryIndexed
    private String displayName;

    @Field
    @NotEmpty
    @QueryIndexed
    private String email;

    @QueryIndexed
    private List<String> invites = new ArrayList<>();

    private Instant lastLogin;

    @Field
    @NotEmpty
    @QueryIndexed
    private String name;

    @Field
    private String photoURL;

    @NotEmpty
    @Field
    private String providerId;

    @NotNull
    @Field
    private Boolean skipAnimation = false;

    @NotNull
    @Field
    private GameVariant gameVariant = GameVariant.ROTTERDAMS;

    @NotNull
    @Field
    private ScreenOrientation screenOrientation = ScreenOrientation.AUTO;

    @NotNull
    @Field
    private Theme theme = Theme.DARK;

    @NotNull
    @Field
    private AiRisc aiRisc = AiRisc.MEDIUM;

    @NotNull
    @Field
    private Boolean autoKnock = Boolean.FALSE;
}
