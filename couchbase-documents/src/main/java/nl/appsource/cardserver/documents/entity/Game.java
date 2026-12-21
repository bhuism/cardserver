package nl.appsource.cardserver.documents.entity;

import jakarta.validation.constraints.NotNull;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.ToString;
import nl.appsource.cardserver.contracts.model.AiRisc;
import nl.appsource.cardserver.contracts.model.Card;
import nl.appsource.cardserver.contracts.model.GameVariant;
import nl.appsource.cardserver.contracts.model.Suit;
import org.springframework.data.annotation.TypeAlias;
import org.springframework.data.couchbase.core.index.CompositeQueryIndex;
import org.springframework.data.couchbase.core.index.QueryIndexed;
import org.springframework.data.couchbase.core.mapping.Document;
import org.springframework.data.couchbase.core.mapping.Field;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Document
@TypeAlias("nl.appsource.cardserver.model.Game")
@CompositeQueryIndex(fields = {"creator", "updated DESC"})
@CompositeQueryIndex(fields = {"boomId", "updated DESC"})
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@ToString
public class Game extends BaseEntity {

    @NotNull
    @Field
    private Integer dealer;

    @Field
    @NotNull
    private Map<Integer, Boolean> say = new HashMap<>();

    @NotNull
    @Field
    private Suit trump;

    @Field
    @NotNull
    private Map<Card, Integer> playerCard = new HashMap<>();

    @Field
    @NotNull
    @QueryIndexed
    private List<String> players = new ArrayList<>();

    @Field
    @NotNull
    private List<Card> turns = new ArrayList<>();

    @Field
    @NotNull
    private Boolean lastTrickOpen = false;

    @Field
    @NotNull
    private GameVariant gameVariant;

    @Field
    @NotNull
    private Integer dealCounter = 0;

    @Field
    @NotNull
    private Set<Integer> roemGeklopt = new HashSet<>();

    @Field
    @QueryIndexed
    private String boomId;

    @Field
    @NotNull
    private AiRisc aiRisc = AiRisc.MEDIUM;
}
