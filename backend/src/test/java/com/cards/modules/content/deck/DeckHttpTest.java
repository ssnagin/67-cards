package com.cards.modules.content.deck;

import com.cards.modules.content.card.Card;
import com.cards.support.AuthenticatedApiTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.http.MediaType;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.startsWith;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * HTTP-тесты колод: права владельца и публичность, режимы игры, пагинация, категории, валидация и удаление.
 */
class DeckHttpTest extends AuthenticatedApiTest {
    private static final String DECKS = "/api/decks";
    private static final String DECK = DECKS + "/{id}";
    private static final JsonMapper JSON = new JsonMapper();

    private Long ownerId;
    private Long otherId;
    private String ownerToken;
    private String otherToken;

    /** Проверяет сценарий: категории принадлежит в коллекция и не может быть удалён пока используется. */
    @Test
    void categoriesBelongToCollectionAndCannotBeDeletedWhileUsed() throws Exception {
        Deck deck = saveDeck(ownerId, "Поле", false); deck.setType(DeckType.JEOPARDY); deck = decks.save(deck);
        var response = mvc.perform(post(DECK + "/categories", deck.getId()).header("Authorization", ownerToken).contentType(MediaType.APPLICATION_JSON).content("{\"title\":\"Наука\"}"))
            .andExpect(status().isOk()).andReturn().getResponse();
        String id = JSON.readTree(response.getContentAsByteArray()).get("id").asString();
        mvc.perform(get(DECK + "/categories", deck.getId()).header("Authorization", otherToken)).andExpect(status().isForbidden());
        Card card = saveCard(deck.getId()); card.setCategoryId(id); cards.save(card);
        mvc.perform(delete(DECK + "/categories/{category}", deck.getId(), id).header("Authorization", ownerToken)).andExpect(status().isConflict());
        card.setCategoryId(null); cards.save(card);
        mvc.perform(delete(DECK + "/categories/{category}", deck.getId(), id).header("Authorization", ownerToken)).andExpect(status().isNoContent());
    }

    /** Проверяет сценарий: владелец может переключает игра режим без изменение карточки. */
    @Test
    void ownerCanSwitchGameModeWithoutChangingCards() throws Exception {
        Deck deck = saveDeck(ownerId, "Викторина", false);
        deck.setType(DeckType.QUIZ);
        deck = decks.save(deck);
        Card card = saveCard(deck.getId());
        String body = "{\"title\":\"Категория\",\"type\":\"JEOPARDY\"}";
        mvc.perform(patch(DECK + "/game-mode", deck.getId()).header("Authorization", otherToken)
            .contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isForbidden());
        mvc.perform(patch(DECK + "/game-mode", deck.getId()).header("Authorization", ownerToken)
            .contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isOk())
            .andExpect(jsonPath("$.type").value("JEOPARDY")).andExpect(jsonPath("$.title").value("Категория"));
      /** Проверяет сценарий: проверяет что. */
        assertThat(cards.findById(card.getId())).isPresent();
        mvc.perform(patch(DECK + "/game-mode", deck.getId()).header("Authorization", ownerToken)
            .contentType(MediaType.APPLICATION_JSON).content("{\"title\":\"Категория\",\"type\":\"QUIZ\"}"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.type").value("QUIZ"));
      /** Проверяет сценарий: проверяет что. */
        assertThat(cards.findById(card.getId())).isPresent();
    }

    /** Проверяет сценарий: создаёт аккаунты. */
    @BeforeEach
    void createAccounts() {
        String suffix = UUID.randomUUID() + "@example.com";
        var owner = createUser("owner-" + suffix, "Мария");
        var other = createUser("reader-" + suffix, "Иван");
        ownerId = owner.getId();
        otherId = other.getId();
        ownerToken = bearer(owner);
        otherToken = bearer(other);
    }

    /** Проверяет сценарий: приватный колода требует владелец и аутентификация. */
    @Test
    void privateDeckRequiresOwnerAndAuthentication() throws Exception {
        Deck deck = saveDeck(ownerId, "Свой набор", false);

        mvc.perform(get(DECK, deck.getId())).andExpect(status().isUnauthorized());
        mvc.perform(get(DECK, deck.getId()).header("Authorization", otherToken))
            .andExpect(status().isForbidden());
        mvc.perform(get(DECK, deck.getId()).header("Authorization", ownerToken))
            .andExpect(status().isOk()).andExpect(jsonPath("$.title").value("Свой набор"));
    }

    /** Проверяет сценарий: другой аккаунт может чтение публичный колода но не может обновление или удаляет это. */
    @Test
    void anotherAccountCanReadPublicDeckButCannotUpdateOrDeleteIt() throws Exception {
        Deck deck = saveDeck(ownerId, "Открытый набор", true);

        mvc.perform(get(DECK, deck.getId()).header("Authorization", otherToken))
            .andExpect(status().isOk()).andExpect(jsonPath("$.isPublic").value(true));
        mvc.perform(put(DECK, deck.getId()).header("Authorization", otherToken)
                .contentType(MediaType.APPLICATION_JSON).content("""
                    {"title":"Изменённое название","isPublic":false}
                    """))
            .andExpect(status().isForbidden());
        mvc.perform(delete(DECK, deck.getId()).header("Authorization", otherToken))
            .andExpect(status().isForbidden());

        Deck saved = decks.findById(deck.getId()).orElseThrow();
      /** Проверяет сценарий: проверяет что. */
        assertThat(saved.getTitle()).isEqualTo("Открытый набор");
      /** Проверяет сценарий: проверяет что. */
        assertThat(saved.isPublic()).isTrue();
    }

    /** Проверяет сценарий: отсутствующий колода возвращает не найден. */
    @Test
    void missingDeckReturnsNotFound() throws Exception {
        mvc.perform(get(DECK, "missing").header("Authorization", ownerToken))
            .andExpect(status().isNotFound());
    }

    /** Проверяет сценарий: создаёт колода для аутентифицированный аккаунт с максимальный поле длины. */
    @Test
    void createsDeckForAuthenticatedAccountWithMaximumFieldLengths() throws Exception {
        String title = "а".repeat(200);
        String description = "б".repeat(2000);

        var response = mvc.perform(post(DECKS).header("Authorization", ownerToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(JSON.writeValueAsString(Map.of("title", title, "description", description, "isPublic", true))))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.ownerId").value(ownerId.intValue()))
            .andExpect(jsonPath("$.title").value(title))
            .andExpect(jsonPath("$.description").value(description))
            .andExpect(jsonPath("$.isPublic").value(true))
            .andReturn().getResponse();

        String id = JSON.readTree(response.getContentAsByteArray()).get("id").asString();
        Deck saved = decks.findById(id).orElseThrow();
      /** Проверяет сценарий: проверяет что. */
        assertThat(saved.getOwnerId()).isEqualTo(ownerId);
      /** Проверяет сценарий: проверяет что. */
        assertThat(saved.getTitle()).isEqualTo(title);
      /** Проверяет сценарий: проверяет что. */
        assertThat(saved.getDescription()).isEqualTo(description);
      /** Проверяет сценарий: проверяет что. */
        assertThat(saved.isPublic()).isTrue();
      /** Проверяет сценарий: проверяет что. */
        assertThat(saved.getCreatedAt()).isNotNull();
      /** Проверяет сценарий: проверяет что. */
        assertThat(saved.getUpdatedAt()).isEqualTo(saved.getCreatedAt());
    }

    /** Проверяет сценарий: перечисляет только принадлежащий колоды в запрошенный порядок и страницы. */
    @Test
    void listsOnlyOwnedDecksInRequestedOrderAndPages() throws Exception {
        Deck last = saveDeck(ownerId, "Второй набор", false);
        Deck first = saveDeck(ownerId, "Первый набор", true);
      /** Проверяет сценарий: save колода. */
        saveDeck(otherId, "Чужой набор", true);

        mvc.perform(get(DECKS).header("Authorization", ownerToken)
                .param("page", "0").param("size", "1").param("sort", "title,desc"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.content.length()").value(1))
            .andExpect(jsonPath("$.content[0].id").value(first.getId()))
            .andExpect(jsonPath("$.number").value(0))
            .andExpect(jsonPath("$.totalElements").value(2))
            .andExpect(jsonPath("$.totalPages").value(2));
        mvc.perform(get(DECKS).header("Authorization", ownerToken)
                .param("page", "1").param("size", "1").param("sort", "title,desc"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.content.length()").value(1))
            .andExpect(jsonPath("$.content[0].id").value(last.getId()))
            .andExpect(jsonPath("$.number").value(1));
    }

    /** Проверяет сценарий: владелец обновляет поля и сохраняет колода идентичность. */
    @Test
    void ownerUpdatesFieldsAndKeepsDeckIdentity() throws Exception {
        Deck deck = saveDeck(ownerId, "Старое название", false);
        Instant originalTime = Instant.parse("2026-01-01T00:00:00Z");
        deck.setCreatedAt(originalTime);
        deck.setUpdatedAt(originalTime);
        decks.save(deck);

        mvc.perform(put(DECK, deck.getId()).header("Authorization", ownerToken)
                .contentType(MediaType.APPLICATION_JSON).content("""
                    {"title":"Новое название","description":"Карточки по истории","isPublic":true}
                    """))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.id").value(deck.getId()))
            .andExpect(jsonPath("$.title").value("Новое название"))
            .andExpect(jsonPath("$.description").value("Карточки по истории"))
            .andExpect(jsonPath("$.isPublic").value(true));

        Deck saved = decks.findById(deck.getId()).orElseThrow();
      /** Проверяет сценарий: проверяет что. */
        assertThat(saved.getOwnerId()).isEqualTo(ownerId);
      /** Проверяет сценарий: проверяет что. */
        assertThat(saved.getTitle()).isEqualTo("Новое название");
      /** Проверяет сценарий: проверяет что. */
        assertThat(saved.getDescription()).isEqualTo("Карточки по истории");
      /** Проверяет сценарий: проверяет что. */
        assertThat(saved.isPublic()).isTrue();
      /** Проверяет сценарий: проверяет что. */
        assertThat(saved.getCreatedAt()).isEqualTo(originalTime);
      /** Проверяет сценарий: проверяет что. */
        assertThat(saved.getUpdatedAt()).isAfter(originalTime);
    }

    /** Проверяет сценарий: отклоняет некорректный создаёт и обновление тела. */
    @ParameterizedTest(name = "Некорректное поле {0}, длина {1}")
    @MethodSource("invalidDeckFields")
    void rejectsInvalidCreateAndUpdateBodies(String field, int length, String value) throws Exception {
        Deck deck = saveDeck(ownerId, "Исходный набор", false);
        var payload = new HashMap<String, Object>(Map.of(
            "title", "Новое название", "description", "Описание", "isPublic", false
        ));
        payload.put(field, value);
        String body = JSON.writeValueAsString(payload);

        mvc.perform(post(DECKS).header("Authorization", ownerToken)
                .contentType(MediaType.APPLICATION_JSON).content(body))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.message").value(startsWith(field + ": ")));
        mvc.perform(put(DECK, deck.getId()).header("Authorization", ownerToken)
                .contentType(MediaType.APPLICATION_JSON).content(body))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.message").value(startsWith(field + ": ")));

      /** Проверяет сценарий: проверяет что. */
        assertThat(decks.findByOwnerId(ownerId)).singleElement().satisfies(saved -> {
          /** Проверяет сценарий: проверяет что. */
            assertThat(saved.getId()).isEqualTo(deck.getId());
          /** Проверяет сценарий: проверяет что. */
            assertThat(saved.getTitle()).isEqualTo("Исходный набор");
          /** Проверяет сценарий: проверяет что. */
            assertThat(saved.getDescription()).isNull();
        });
    }

    /** Проверяет сценарий: некорректный колода поля. */
    static Stream<Arguments> invalidDeckFields() {
        return Stream.of(
            Arguments.of("title", 3, "   "),
            Arguments.of("title", 201, "а".repeat(201)),
            Arguments.of("description", 2001, "а".repeat(2001))
        );
    }

    /** Проверяет сценарий: владелец удаляет только запрошенный колода и свой карточки. */
    @Test
    void ownerDeletesOnlyRequestedDeckAndItsCards() throws Exception {
        Deck target = saveDeck(ownerId, "Удаляемый набор", false);
        Deck other = saveDeck(ownerId, "Сохраняемый набор", false);
        Card targetCard = saveCard(target.getId());
        Card otherCard = saveCard(other.getId());

        mvc.perform(delete(DECK, target.getId()).header("Authorization", ownerToken))
            .andExpect(status().isNoContent());

      /** Проверяет сценарий: проверяет что. */
        assertThat(decks.findById(target.getId())).isEmpty();
      /** Проверяет сценарий: проверяет что. */
        assertThat(cards.findById(targetCard.getId())).isEmpty();
      /** Проверяет сценарий: проверяет что. */
        assertThat(decks.findById(other.getId())).isPresent();
      /** Проверяет сценарий: проверяет что. */
        assertThat(cards.findById(otherCard.getId())).isPresent();
    }
}
