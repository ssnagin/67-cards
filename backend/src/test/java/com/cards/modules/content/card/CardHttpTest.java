package com.cards.modules.content.card;

import com.cards.modules.content.deck.Deck;
import com.cards.support.AuthenticatedApiTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.RequestBuilder;
import org.springframework.test.web.servlet.ResultMatcher;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class CardHttpTest extends AuthenticatedApiTest {
    private static final String CARDS = "/api/decks/{deckId}/cards";
    private static final String CARD = CARDS + "/{cardId}";
    private static final JsonMapper JSON = new JsonMapper();
    private static final String CARD_BODY = """
        {
          "front":{"blocks":[{"type":"text","content":"Столица Франции?"}]},
          "back":{"blocks":[{"type":"text","content":"Париж"}]}
        }
        """;

    private Long ownerId;
    private String ownerToken;
    private String readerToken;

    @Test
    void preservesMultipleCorrectAnswersAndRule() throws Exception {
        Deck deck = saveDeck(ownerId, "Ответы", false);
        Card card = saveCard(deck.getId());
        String body = CARD_BODY.replaceFirst("\\{", "{\"quizOptions\":[\"А\",\"Б\",\"В\"],\"correctOption\":0,\"correctOptions\":[0,2],\"answerRule\":\"ALL\",");
        mvc.perform(put(CARD, deck.getId(), card.getId()).header("Authorization", ownerToken).contentType(MediaType.APPLICATION_JSON).content(body))
            .andExpect(status().isOk()).andExpect(jsonPath("$.correctOptions[1]").value(2)).andExpect(jsonPath("$.answerRule").value("ALL"));
        mvc.perform(put(CARD, deck.getId(), card.getId()).header("Authorization", ownerToken).contentType(MediaType.APPLICATION_JSON).content(CARD_BODY))
            .andExpect(status().isOk()).andExpect(jsonPath("$.correctOptions[1]").value(2)).andExpect(jsonPath("$.answerRule").value("ALL"));
    }

    @Test
    void batchCreatesCardsOnlyInAnOwnedDeck() throws Exception {
        Deck deck = saveDeck(ownerId, "Шаблон", false);
        String batch = "{\"cards\":[" + CARD_BODY + "," + CARD_BODY + "]}";
        mvc.perform(post(CARDS + "/batch", deck.getId()).header("Authorization", readerToken)
            .contentType(MediaType.APPLICATION_JSON).content(batch)).andExpect(status().isForbidden());
        mvc.perform(post(CARDS + "/batch", deck.getId()).header("Authorization", ownerToken)
            .contentType(MediaType.APPLICATION_JSON).content(batch)).andExpect(status().isCreated())
            .andExpect(jsonPath("$.length()").value(2));
        assertThat(cards.findByDeckId(deck.getId())).hasSize(2);
    }

    @Test
    void imageIsPreservedForOlderClientsAndCanBeExplicitlyRemoved() throws Exception {
        Deck deck = saveDeck(ownerId, "География", false);
        Card card = saveCard(deck.getId());
        UUID imageId = UUID.randomUUID();
        card.setImageId(imageId.toString());
        cards.save(card);
        mvc.perform(put(CARD, deck.getId(), card.getId()).header("Authorization", ownerToken)
            .contentType(MediaType.APPLICATION_JSON).content(CARD_BODY)).andExpect(status().isOk())
            .andExpect(jsonPath("$.imageId").value(imageId.toString()));
        mvc.perform(put(CARD, deck.getId(), card.getId()).header("Authorization", ownerToken)
            .contentType(MediaType.APPLICATION_JSON).content(CARD_BODY.replaceFirst("\\{", "{\"imageId\":null,")))
            .andExpect(status().isOk()).andExpect(jsonPath("$.imageId").doesNotExist());
    }

    @BeforeEach
    void createAccounts() {
        String suffix = UUID.randomUUID() + "@example.com";
        var owner = createUser("card-owner-" + suffix, "Мария");
        ownerId = owner.getId();
        ownerToken = bearer(owner);
        readerToken = bearer(createUser("card-reader-" + suffix, "Иван"));
    }

    @Test
    void createsCardInPathDeckAndPreservesOrderedContent() throws Exception {
        Deck deck = saveDeck(ownerId, "География", false);
        Deck anotherDeck = saveDeck(ownerId, "Соседняя колода", false);
        Card existing = saveCard(anotherDeck.getId());
        String body = JSON.writeValueAsString(Map.of(
            "id", existing.getId(),
            "deckId", anotherDeck.getId(),
            "front", Map.of("blocks", List.of(
                Map.of("type", "text", "content", "Сколько будет 2 × 3?"),
                Map.of("type", "table", "data", List.of(List.of("a", "b"), List.of(2, 3)))
            )),
            "back", Map.of("blocks", List.of(Map.of("type", "text", "content", "6")))
        ));

        var response = mvc.perform(post(CARDS, deck.getId()).header("Authorization", ownerToken)
                .contentType(MediaType.APPLICATION_JSON).content(body))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.deckId").value(deck.getId()))
            .andReturn().getResponse();

        String id = JSON.readTree(response.getContentAsByteArray()).get("id").asString();
        assertThat(id).isNotBlank().isNotEqualTo(existing.getId());
        mvc.perform(get(CARD, deck.getId(), id).header("Authorization", ownerToken))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.front.blocks[0].content").value("Сколько будет 2 × 3?"))
            .andExpect(jsonPath("$.front.blocks[1].type").value("table"))
            .andExpect(jsonPath("$.front.blocks[1].data[1][1]").value(3))
            .andExpect(jsonPath("$.back.blocks[0].content").value("6"));
        assertThat(cards.findById(existing.getId()).orElseThrow().getDeckId()).isEqualTo(anotherDeck.getId());
        assertThat(decks.findById(deck.getId()).orElseThrow().getUpdatedAt()).isNotNull();
        assertThat(decks.findById(anotherDeck.getId()).orElseThrow().getUpdatedAt()).isNull();
    }

    @Test
    void listsOnlyCardsInRequestedDeckAndReturnsEmptyArrayForEmptyDeck() throws Exception {
        Deck deck = saveDeck(ownerId, "География", false);
        Deck anotherDeck = saveDeck(ownerId, "История", false);
        saveCard(anotherDeck.getId());

        mvc.perform(get(CARDS, deck.getId()).header("Authorization", ownerToken))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.length()").value(0));

        Card card = saveCard(deck.getId());
        mvc.perform(get(CARDS, deck.getId()).header("Authorization", ownerToken))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.length()").value(1))
            .andExpect(jsonPath("$[0].id").value(card.getId()));
    }

    @Test
    void updateReplacesBothSidesAndKeepsCardInItsDeck() throws Exception {
        Deck deck = saveDeck(ownerId, "География", false);
        Deck anotherDeck = saveDeck(ownerId, "История", false);
        Card card = saveCard(deck.getId());
        Card anotherCard = saveCard(anotherDeck.getId());
        var body = JSON.readTree(CARD_BODY).asObject();
        body.put("id", anotherCard.getId());
        body.put("deckId", anotherDeck.getId());

        mvc.perform(put(CARD, deck.getId(), card.getId()).header("Authorization", ownerToken)
                .contentType(MediaType.APPLICATION_JSON).content(JSON.writeValueAsString(body)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.id").value(card.getId()))
            .andExpect(jsonPath("$.deckId").value(deck.getId()));

        Card saved = cards.findById(card.getId()).orElseThrow();
        assertThat(saved.getDeckId()).isEqualTo(deck.getId());
        assertThat(saved.getFront().getBlocks().getFirst().getContent()).isEqualTo("Столица Франции?");
        assertThat(saved.getBack().getBlocks().getFirst().getContent()).isEqualTo("Париж");
        assertThat(cards.findById(anotherCard.getId()).orElseThrow().getFront()).isNull();
        assertThat(decks.findById(deck.getId()).orElseThrow().getUpdatedAt()).isNotNull();
    }

    @Test
    void deletesOnlyRequestedCardAndReportsRepeatDeleteAsNotFound() throws Exception {
        Deck deck = saveDeck(ownerId, "География", false);
        Card card = saveCard(deck.getId());
        Card remaining = saveCard(deck.getId());

        mvc.perform(delete(CARD, deck.getId(), card.getId()).header("Authorization", ownerToken))
            .andExpect(status().isNoContent());
        mvc.perform(delete(CARD, deck.getId(), card.getId()).header("Authorization", ownerToken))
            .andExpect(status().isNotFound());

        assertThat(cards.findById(card.getId())).isEmpty();
        assertThat(cards.findById(remaining.getId())).isPresent();
        assertThat(decks.findById(deck.getId()).orElseThrow().getUpdatedAt()).isNotNull();
    }

    @Test
    void anonymousRequestCannotReadOrWriteEvenInPublicDeck() throws Exception {
        Deck deck = saveDeck(ownerId, "Публичный набор", true);
        Card card = saveCard(deck.getId());

        expect(status().isUnauthorized(),
            get(CARDS, deck.getId()),
            get(CARD, deck.getId(), card.getId()),
            post(CARDS, deck.getId()).contentType(MediaType.APPLICATION_JSON).content(CARD_BODY),
            put(CARD, deck.getId(), card.getId()).contentType(MediaType.APPLICATION_JSON).content(CARD_BODY),
            delete(CARD, deck.getId(), card.getId()));
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void anotherAccountCanOnlyReadCardsInPublicDeck(boolean isPublic) throws Exception {
        Deck deck = saveDeck(ownerId, "Чужой набор", isPublic);
        Card card = saveCard(deck.getId());
        ResultMatcher readStatus = isPublic ? status().isOk() : status().isForbidden();

        expect(readStatus,
            get(CARDS, deck.getId()).header("Authorization", readerToken),
            get(CARD, deck.getId(), card.getId()).header("Authorization", readerToken));
        expect(status().isForbidden(),
            post(CARDS, deck.getId()).header("Authorization", readerToken)
                .contentType(MediaType.APPLICATION_JSON).content(CARD_BODY),
            put(CARD, deck.getId(), card.getId()).header("Authorization", readerToken)
                .contentType(MediaType.APPLICATION_JSON).content(CARD_BODY),
            delete(CARD, deck.getId(), card.getId()).header("Authorization", readerToken));

        assertOnlyOriginalCardRemains(deck, card);
    }

    @Test
    void missingDeckReturnsNotFoundForListAndCreate() throws Exception {
        expect(status().isNotFound(),
            get(CARDS, "missing").header("Authorization", ownerToken),
            post(CARDS, "missing").header("Authorization", ownerToken)
                .contentType(MediaType.APPLICATION_JSON).content(CARD_BODY));
        assertThat(cards.findByDeckId("missing")).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void itemRoutesRejectMissingCardOrCardFromAnotherDeck(boolean existingCard) throws Exception {
        Deck deck = saveDeck(ownerId, "География", false);
        Deck anotherDeck = saveDeck(ownerId, "История", false);
        Card unrelated = saveCard(anotherDeck.getId());
        String id = existingCard ? unrelated.getId() : "missing";

        expect(status().isNotFound(),
            get(CARD, deck.getId(), id).header("Authorization", ownerToken),
            put(CARD, deck.getId(), id).header("Authorization", ownerToken)
                .contentType(MediaType.APPLICATION_JSON).content(CARD_BODY),
            delete(CARD, deck.getId(), id).header("Authorization", ownerToken));

        assertThat(cards.findByDeckId(deck.getId())).isEmpty();
        assertOnlyOriginalCardRemains(anotherDeck, unrelated);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "{", "{\"front\":{\"blocks\":{}}}"})
    void rejectsUnreadableRequestBodiesWithoutWriting(String body) throws Exception {
        Deck deck = saveDeck(ownerId, "География", false);
        Card card = saveCard(deck.getId());

        expect(status().isBadRequest(),
            post(CARDS, deck.getId()).header("Authorization", ownerToken)
                .contentType(MediaType.APPLICATION_JSON).content(body),
            put(CARD, deck.getId(), card.getId()).header("Authorization", ownerToken)
                .contentType(MediaType.APPLICATION_JSON).content(body));

        assertOnlyOriginalCardRemains(deck, card);
    }

    private void expect(ResultMatcher result, RequestBuilder... requests) throws Exception {
        for (RequestBuilder request : requests) {
            mvc.perform(request).andExpect(result);
        }
    }

    private void assertOnlyOriginalCardRemains(Deck deck, Card original) {
        assertThat(cards.findByDeckId(deck.getId())).singleElement().satisfies(saved -> {
            assertThat(saved.getId()).isEqualTo(original.getId());
            assertThat(saved.getFront()).isNull();
            assertThat(saved.getBack()).isNull();
        });
    }
}
