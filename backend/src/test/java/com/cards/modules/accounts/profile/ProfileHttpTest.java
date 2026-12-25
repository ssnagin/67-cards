package com.cards.modules.accounts.profile;

import com.cards.modules.accounts.persistence.Users;
import com.cards.modules.content.card.Card;
import com.cards.modules.content.deck.Deck;
import com.cards.support.AuthenticatedApiTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.http.MediaType;
import tools.jackson.databind.json.JsonMapper;

import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.startsWith;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * HTTP-тесты профиля: чтение текущего пользователя, обновление с сохранением старого JWT, уникальность email и удаление аккаунта с контентом.
 */
class ProfileHttpTest extends AuthenticatedApiTest {
    private static final String PROFILE = "/api/users/me";
    private static final JsonMapper JSON = new JsonMapper();

    private Users account;
    private String authorization;

    /** Проверяет сценарий: создаёт аккаунт. */
    @BeforeEach
    void createAccount() {
        account = createUser("profile-" + UUID.randomUUID() + "@example.com", "Мария");
        authorization = bearer(account);
    }

    /** Проверяет сценарий: текущий аккаунт использует токен идентичность и возвращает публичный профиль поля. */
    @Test
    void currentAccountUsesTokenIdentityAndReturnsPublicProfileFields() throws Exception {
        mvc.perform(get(PROFILE).header("Authorization", authorization))
            .andExpect(status().isOk())
            .andExpect(header().string("Cache-Control", "no-store"))
            .andExpect(jsonPath("$.id").value(account.getId().intValue()))
            .andExpect(jsonPath("$.username").value("Мария"))
            .andExpect(jsonPath("$.email").value(account.getEmail()))
            .andExpect(jsonPath("$.role").value("USER"))
            .andExpect(jsonPath("$.password").doesNotHaveJsonPath())
            .andExpect(jsonPath("$.passwordHash").doesNotHaveJsonPath());
    }

    /** Проверяет сценарий: неаутентифицированный запрос не может чтение профиль. */
    @Test
    void unauthenticatedRequestCannotReadProfile() throws Exception {
        mvc.perform(get(PROFILE)).andExpect(status().isUnauthorized());
    }

    /** Проверяет сценарий: профиль обновление сохраняет старый токен работоспособный и хранит пароль хеш. */
    @Test
    void profileUpdateKeepsOldTokenUsableAndStoresPasswordHash() throws Exception {
        String newEmail = "changed@example.com";
        String newPassword = "я".repeat(72);

        mvc.perform(patch(PROFILE).header("Authorization", authorization)
                .contentType(MediaType.APPLICATION_JSON)
                .content(JSON.writeValueAsString(Map.of("email", newEmail, "password", newPassword, "currentPassword", "Abcdef12"))))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.email").value(newEmail))
            .andExpect(jsonPath("$.passwordHash").doesNotHaveJsonPath());

        mvc.perform(get(PROFILE).header("Authorization", authorization))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.id").value(account.getId().intValue()))
            .andExpect(jsonPath("$.email").value(newEmail));

        Users updated = users.findById(account.getId()).orElseThrow();
      /** Проверяет сценарий: проверяет что. */
        assertThat(updated.getEmail()).isEqualTo(newEmail);
      /** Проверяет сценарий: проверяет что. */
        assertThat(updated.getPasswordHash()).isNotEqualTo(newPassword);
      /** Проверяет сценарий: проверяет что. */
        assertThat(passwordEncoder.matches(newPassword, updated.getPasswordHash())).isTrue();
      /** Проверяет сценарий: проверяет что. */
        assertThat(passwordEncoder.matches("Abcdef12", updated.getPasswordHash())).isFalse();
    }

    /** Проверяет сценарий: повторный email возвращает конфликт без изменение аккаунт. */
    @Test
    void duplicateEmailReturnsConflictWithoutChangingAccount() throws Exception {
        Users other = createUser("already-used@example.com", "Иван");

        mvc.perform(patch(PROFILE).header("Authorization", authorization)
                .contentType(MediaType.APPLICATION_JSON)
                .content(JSON.writeValueAsString(Map.of("email", other.getEmail(), "password", "NewPassword123", "currentPassword", "Abcdef12"))))
            .andExpect(status().isConflict());

      /** Проверяет сценарий: проверяет аккаунт неизменённый. */
        assertAccountUnchanged();
    }

    /** Проверяет сценарий: отклоняет некорректный изменения. */
    @ParameterizedTest(name = "Некорректное поле {0}, длина {1}")
    @MethodSource("invalidProfileFields")
    void rejectsInvalidChanges(String field, int length, String value) throws Exception {
        mvc.perform(patch(PROFILE).header("Authorization", authorization)
                .contentType(MediaType.APPLICATION_JSON)
                .content(JSON.writeValueAsString(Map.of(field, value))))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.message").value(startsWith(field + ": ")));

      /** Проверяет сценарий: проверяет аккаунт неизменённый. */
        assertAccountUnchanged();
    }

    /** Проверяет сценарий: некорректный профиль поля. */
    static Stream<Arguments> invalidProfileFields() {
        return Stream.of(
            Arguments.of("email", 9, "bad-email"),
            Arguments.of("password", 0, ""),
            Arguments.of("password", 7, "a".repeat(7)),
            Arguments.of("password", 73, "я".repeat(73))
        );
    }

    /** Проверяет сценарий: аккаунт удаление удаляет только свой колоды и карточки. */
    @Test
    void accountDeletionRemovesOnlyItsDecksAndCards() throws Exception {
        Users other = createUser("other-owner@example.com", "Иван");
        Deck ownedDeck = saveDeck(account.getId(), "Свой набор", false);
        Deck foreignDeck = saveDeck(other.getId(), "Чужой набор", false);
        Card ownedCard = saveCard(ownedDeck.getId());
        Card foreignCard = saveCard(foreignDeck.getId());

        mvc.perform(delete(PROFILE).header("Authorization", authorization))
            .andExpect(status().isNoContent());

      /** Проверяет сценарий: проверяет что. */
        assertThat(users.findById(account.getId())).isEmpty();
      /** Проверяет сценарий: проверяет что. */
        assertThat(decks.findById(ownedDeck.getId())).isEmpty();
      /** Проверяет сценарий: проверяет что. */
        assertThat(cards.findById(ownedCard.getId())).isEmpty();
      /** Проверяет сценарий: проверяет что. */
        assertThat(users.findById(other.getId())).isPresent();
      /** Проверяет сценарий: проверяет что. */
        assertThat(decks.findById(foreignDeck.getId())).isPresent();
      /** Проверяет сценарий: проверяет что. */
        assertThat(cards.findById(foreignCard.getId())).isPresent();
        mvc.perform(get(PROFILE).header("Authorization", authorization))
            .andExpect(status().isNotFound());
    }

    /** Проверяет сценарий: проверяет аккаунт неизменённый. */
    private void assertAccountUnchanged() {
        Users saved = users.findById(account.getId()).orElseThrow();
      /** Проверяет сценарий: проверяет что. */
        assertThat(saved.getEmail()).isEqualTo(account.getEmail());
      /** Проверяет сценарий: проверяет что. */
        assertThat(saved.getPasswordHash()).isEqualTo(account.getPasswordHash());
    }
}
