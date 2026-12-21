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

/**
 * HTTP-тесты карточек: множественные ответы, пакетное создание, изображения, порядок, права чтения/записи и отклонение некорректных тел.
 */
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

    /** Проверяет сценарий: сохраняет несколько правильный ответы и правило. */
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

    /** Проверяет сценарий: пакет создаёт карточки только в один принадлежащий колода. */
    @Test
    void batchCreatesCardsOnlyInAnOwnedDeck() throws Exception {
        Deck deck = saveDeck(ownerId, "Шаблон", false);
        String batch = "{\"cards\":[" + CARD_BODY + "," + CARD_BODY + "]}";
        mvc.perform(post(CARDS + "/batch", deck.getId()).header("Authorization", readerToken)
            .contentType(MediaType.APPLICATION_JSON).content(batch)).andExpect(status().isForbidden());
        mvc.perform(post(CARDS + "/batch", deck.getId()).header("Authorization", ownerToken)
            .contentType(MediaType.APPLICATION_JSON).content(batch)).andExpect(status().isCreated())
            .andExpect(jsonPath("$.length()").value(2));
      /** Проверяет сценарий: проверяет что. */
        assertThat(cards.findByDeckId(deck.getId())).hasSize(2);
    }

    /** Проверяет сценарий: изображение является сохранён для старый клиенты и может быть явно удалён. */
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

    /** Проверяет сценарий: создаёт аккаунты. */
    @BeforeEach
    void createAccounts() {
        String suffix = UUID.randomUUID() + "@example.com";
        var owner = createUser("card-owner-" + suffix, "Мария");
        ownerId = owner.getId();
        ownerToken = bearer(owner);
        readerToken = bearer(createUser("card-reader-" + suffix, "Иван"));
    }

    /** Проверяет сценарий: создаёт карточка в путь колода и сохраняет упорядоченный контент. */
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
      /** Проверяет сценарий: проверяет что. */
        assertThat(id).isNotBlank().isNotEqualTo(existing.getId());
        mvc.perform(get(CARD, deck.getId(), id).header("Authorization", ownerToken))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.front.blocks[0].content").value("Сколько будет 2 × 3?"))
            .andExpect(jsonPath("$.front.blocks[1].type").value("table"))
            .andExpect(jsonPath("$.front.blocks[1].data[1][1]").value(3))
            .andExpect(jsonPath("$.back.blocks[0].content").value("6"));
      /** Проверяет сценарий: проверяет что. */
        assertThat(cards.findById(existing.getId()).orElseThrow().getDeckId()).isEqualTo(anotherDeck.getId());
      /** Проверяет сценарий: проверяет что. */
        assertThat(decks.findById(deck.getId()).orElseThrow().getUpdatedAt()).isNotNull();
      /** Проверяет сценарий: проверяет что. */
        assertThat(decks.findById(anotherDeck.getId()).orElseThrow().getUpdatedAt()).isNull();
    }

    /** Проверяет сценарий: перечисляет только карточки в запрошенный колода и возвращает пустой массив для пустой колода. */
    @Test
    void listsOnlyCardsInRequestedDeckAndReturnsEmptyArrayForEmptyDeck() throws Exception {
        Deck deck = saveDeck(ownerId, "География", false);
        Deck anotherDeck = saveDeck(ownerId, "История", false);
      /** Проверяет сценарий: save карточка. */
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

    /** Проверяет сценарий: обновление заменяет оба стороны и сохраняет карточка в свой колода. */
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
      /** Проверяет сценарий: проверяет что. */
        assertThat(saved.getDeckId()).isEqualTo(deck.getId());
      /** Проверяет сценарий: проверяет что. */
        assertThat(saved.getFront().getBlocks().getFirst().getContent()).isEqualTo("Столица Франции?");
      /** Проверяет сценарий: проверяет что. */
        assertThat(saved.getBack().getBlocks().getFirst().getContent()).isEqualTo("Париж");
      /** Проверяет сценарий: проверяет что. */
        assertThat(cards.findById(anotherCard.getId()).orElseThrow().getFront()).isNull();
      /** Проверяет сценарий: проверяет что. */
        assertThat(decks.findById(deck.getId()).orElseThrow().getUpdatedAt()).isNotNull();
    }

    /** Проверяет сценарий: удаляет только запрошенный карточка и сообщает повторный удаляет как не найден. */
    @Test
    void deletesOnlyRequestedCardAndReportsRepeatDeleteAsNotFound() throws Exception {
        Deck deck = saveDeck(ownerId, "География", false);
        Card card = saveCard(deck.getId());
        Card remaining = saveCard(deck.getId());

        mvc.perform(delete(CARD, deck.getId(), card.getId()).header("Authorization", ownerToken))
            .andExpect(status().isNoContent());
        mvc.perform(delete(CARD, deck.getId(), card.getId()).header("Authorization", ownerToken))
            .andExpect(status().isNotFound());

      /** Проверяет сценарий: проверяет что. */
        assertThat(cards.findById(card.getId())).isEmpty();
      /** Проверяет сценарий: проверяет что. */
        assertThat(cards.findById(remaining.getId())).isPresent();
      /** Проверяет сценарий: проверяет что. */
        assertThat(decks.findById(deck.getId()).orElseThrow().getUpdatedAt()).isNotNull();
    }

    /** Проверяет сценарий: анонимный запрос не может чтение или запись даже в публичный колода. */
    @Test
    void anonymousRequestCannotReadOrWriteEvenInPublicDeck() throws Exception {
        Deck deck = saveDeck(ownerId, "Публичный набор", true);
        Card card = saveCard(deck.getId());

      /** Проверяет сценарий: ожидает. */
        expect(status().isUnauthorized(),
          /** Проверяет сценарий: get. */
            get(CARDS, deck.getId()),
          /** Проверяет сценарий: get. */
            get(CARD, deck.getId(), card.getId()),
          /** Проверяет сценарий: post. */
            post(CARDS, deck.getId()).contentType(MediaType.APPLICATION_JSON).content(CARD_BODY),
          /** Проверяет сценарий: put. */
            put(CARD, deck.getId(), card.getId()).contentType(MediaType.APPLICATION_JSON).content(CARD_BODY),
          /** Проверяет сценарий: удаляет. */
            delete(CARD, deck.getId(), card.getId()));
    }

    /** Проверяет сценарий: другой аккаунт может только чтение карточки в публичный колода. */
    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void anotherAccountCanOnlyReadCardsInPublicDeck(boolean isPublic) throws Exception {
        Deck deck = saveDeck(ownerId, "Чужой набор", isPublic);
        Card card = saveCard(deck.getId());
        ResultMatcher readStatus = isPublic ? status().isOk() : status().isForbidden();

      /** Проверяет сценарий: ожидает. */
        expect(readStatus,
          /** Проверяет сценарий: get. */
            get(CARDS, deck.getId()).header("Authorization", readerToken),
          /** Проверяет сценарий: get. */
            get(CARD, deck.getId(), card.getId()).header("Authorization", readerToken));
      /** Проверяет сценарий: ожидает. */
        expect(status().isForbidden(),
          /** Проверяет сценарий: post. */
            post(CARDS, deck.getId()).header("Authorization", readerToken)
                .contentType(MediaType.APPLICATION_JSON).content(CARD_BODY),
          /** Проверяет сценарий: put. */
            put(CARD, deck.getId(), card.getId()).header("Authorization", readerToken)
                .contentType(MediaType.APPLICATION_JSON).content(CARD_BODY),
          /** Проверяет сценарий: удаляет. */
            delete(CARD, deck.getId(), card.getId()).header("Authorization", readerToken));

      /** Проверяет сценарий: проверяет только исходный карточка остаётся. */
        assertOnlyOriginalCardRemains(deck, card);
    }

    /** Проверяет сценарий: отсутствующий колода возвращает не найден для список и создаёт. */
    @Test
    void missingDeckReturnsNotFoundForListAndCreate() throws Exception {
      /** Проверяет сценарий: ожидает. */
        expect(status().isNotFound(),
          /** Проверяет сценарий: get. */
            get(CARDS, "missing").header("Authorization", ownerToken),
          /** Проверяет сценарий: post. */
            post(CARDS, "missing").header("Authorization", ownerToken)
                .contentType(MediaType.APPLICATION_JSON).content(CARD_BODY));
      /** Проверяет сценарий: проверяет что. */
        assertThat(cards.findByDeckId("missing")).isEmpty();
    }

    /** Проверяет сценарий: элемент маршруты отклоняет отсутствующий карточка или карточка из другой колода. */
    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void itemRoutesRejectMissingCardOrCardFromAnotherDeck(boolean existingCard) throws Exception {
        Deck deck = saveDeck(ownerId, "География", false);
        Deck anotherDeck = saveDeck(ownerId, "История", false);
        Card unrelated = saveCard(anotherDeck.getId());
        String id = existingCard ? unrelated.getId() : "missing";

      /** Проверяет сценарий: ожидает. */
        expect(status().isNotFound(),
          /** Проверяет сценарий: get. */
            get(CARD, deck.getId(), id).header("Authorization", ownerToken),
          /** Проверяет сценарий: put. */
            put(CARD, deck.getId(), id).header("Authorization", ownerToken)
                .contentType(MediaType.APPLICATION_JSON).content(CARD_BODY),
          /** Проверяет сценарий: удаляет. */
            delete(CARD, deck.getId(), id).header("Authorization", ownerToken));

      /** Проверяет сценарий: проверяет что. */
        assertThat(cards.findByDeckId(deck.getId())).isEmpty();
      /** Проверяет сценарий: проверяет только исходный карточка остаётся. */
        assertOnlyOriginalCardRemains(anotherDeck, unrelated);
    }

    /** Проверяет сценарий: отклоняет нечитаемый запрос тела без запись. */
    @ParameterizedTest
    @ValueSource(strings = {"", "{", "{\"front\":{\"blocks\":{}}}"})
    void rejectsUnreadableRequestBodiesWithoutWriting(String body) throws Exception {
        Deck deck = saveDeck(ownerId, "География", false);
        Card card = saveCard(deck.getId());

      /** Проверяет сценарий: ожидает. */
        expect(status().isBadRequest(),
          /** Проверяет сценарий: post. */
            post(CARDS, deck.getId()).header("Authorization", ownerToken)
                .contentType(MediaType.APPLICATION_JSON).content(body),
          /** Проверяет сценарий: put. */
            put(CARD, deck.getId(), card.getId()).header("Authorization", ownerToken)
                .contentType(MediaType.APPLICATION_JSON).content(body));

      /** Проверяет сценарий: проверяет только исходный карточка остаётся. */
        assertOnlyOriginalCardRemains(deck, card);
    }

    /** Проверяет сценарий: ожидает. */
    private void expect(ResultMatcher result, RequestBuilder... requests) throws Exception {
        for (RequestBuilder request : requests) {
            mvc.perform(request).andExpect(result);
        }
    }

    /** Проверяет сценарий: проверяет только исходный карточка остаётся. */
    private void assertOnlyOriginalCardRemains(Deck deck, Card original) {
      /** Проверяет сценарий: проверяет что. */
        assertThat(cards.findByDeckId(deck.getId())).singleElement().satisfies(saved -> {
          /** Проверяет сценарий: проверяет что. */
            assertThat(saved.getId()).isEqualTo(original.getId());
          /** Проверяет сценарий: проверяет что. */
            assertThat(saved.getFront()).isNull();
          /** Проверяет сценарий: проверяет что. */
            assertThat(saved.getBack()).isNull();
        });
    }
}
