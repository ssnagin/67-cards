package com.cards.modules.accounts.profile;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import jakarta.validation.Validation;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

/**
 * Тесты UpdateProfileRequest: изменяемые char[] вместо String, отсутствие паролей
 * в toString() и очистка массивов при ошибках валидации и поиска пользователя.
 */
class UpdateProfileRequestTest {
    /** Проверяет десериализацию паролей в char[] и отсутствие секретов в toString(). */
    @Test
    void jsonUsesMutableArraysAndObjectToStringDoesNotExposePasswords() {
        var request = new JsonMapper().readValue("{\"password\":\"secret123\",\"currentPassword\":\"oldsecret\"}", UpdateProfileRequest.class);
        assertThat(request.password()).containsExactly("secret123".toCharArray());
        assertThat(request.currentPassword()).containsExactly("oldsecret".toCharArray());
        assertThat(request.toString()).doesNotContain("secret123", "oldsecret");
        request.clearPasswords();
    }

    /** Проверяет очистку обоих паролей при нарушении валидации до вызова сервиса. */
    @Test
    void validationFailureClearsBothArraysBeforeReturning() {
        var service = mock(UserService.class);
        var current = mock(CurrentUserService.class);
        try (var factory = Validation.buildDefaultValidatorFactory()) {
            var controller = new ProfileController(service, current, factory.getValidator());
            char[] password = "short".toCharArray();
            char[] currentPassword = "oldsecret".toCharArray();
            var request = new UpdateProfileRequest(null, password, null, null, currentPassword);
            assertThrows(RuntimeException.class, () -> controller.update(request));
            assertArrayEquals(new char[password.length], password);
            assertArrayEquals(new char[currentPassword.length], currentPassword);
            verifyNoInteractions(service, current);
        }
    }

    /** Проверяет очистку паролей при исключении поиска текущего пользователя. */
    @Test
    void userLookupFailureAlsoClearsBothArrays() {
        var service = mock(UserService.class);
        var current = mock(CurrentUserService.class);
        when(current.getCurrentUserId()).thenThrow(new IllegalStateException("User lookup failed"));
        try (var factory = Validation.buildDefaultValidatorFactory()) {
            var controller = new ProfileController(service, current, factory.getValidator());
            char[] password = "secret123".toCharArray();
            char[] currentPassword = "oldsecret".toCharArray();
            var request = new UpdateProfileRequest(null, password, null, null, currentPassword);
            assertThrows(IllegalStateException.class, () -> controller.update(request));
            assertArrayEquals(new char[password.length], password);
            assertArrayEquals(new char[currentPassword.length], currentPassword);
            verifyNoInteractions(service);
        }
    }
}
