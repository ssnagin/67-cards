package com.cards.modules.accounts.auth;

import com.cards.modules.accounts.persistence.Role;
import com.cards.modules.accounts.persistence.UserRepository;
import com.cards.modules.accounts.persistence.Users;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.ProviderManager;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * Интеграционные тесты входа и refresh-токенов с настоящим DaoAuthenticationProvider:
 * вход по имени или email, приоритет email, защита от перенаправления токенов и отзыв семьи.
 */
class AuthServiceLoginTest {
    private static final String EMAIL = "maria@example.com";
    private static final String NAME = "Мария";
    private static final String PASSWORD = "Abcdef12";
    private final UserRepository users = mock(UserRepository.class);
    private final JwtService jwt = mock(JwtService.class);
    private final RefreshTokenService tokens = mock(RefreshTokenService.class);
    private final PasswordEncoder encoder = mock(PasswordEncoder.class);
    private final Users account = account(42L, EMAIL, NAME);
    private AuthService service;

    private static Users account(long id, String email, String name) {
        var user = new Users(email, name, "hash-" + id, Role.USER);
        ReflectionTestUtils.setField(user, "id", id);
        return user;
    }

    /** Настраивает реальный провайдер аутентификации Spring и моки репозитория/токенов. */
    @BeforeEach
    void configureAuthentication() {
        // Real Spring authentication keeps the password check and principal mapping under test.
        var details = new CustomUserDetailsService(users);
        var provider = new DaoAuthenticationProvider(details);
        provider.setPasswordEncoder(encoder);
        service = new AuthService(users, encoder, new ProviderManager(provider), jwt, tokens, details);
        when(users.findByUsername(NAME)).thenReturn(Optional.of(account));
        when(users.findByEmail(EMAIL)).thenReturn(Optional.of(account));
        when(users.findById(42L)).thenReturn(Optional.of(account));
        // Spring also encodes a dummy password for unknown accounts.
        when(encoder.encode(anyString())).thenReturn("dummy-hash");
        when(encoder.matches(PASSWORD, account.getPasswordHash())).thenReturn(true);
        when(jwt.generateAccessToken(any(UserDetails.class), eq(42L))).thenReturn("access");
        when(tokens.issue(42L)).thenReturn("refresh");
    }

    /** Проверяет, что вход по username и по email выдаёт пару токенов одному владельцу. */
    @ParameterizedTest
    @ValueSource(strings = {NAME, EMAIL})
    void bothIdentifiersIssueTokensForTheSameAccount(String identifier) {
        assertLogin(identifier);
    }

    /** Проверяет успешный вход и выдачу access/refresh-токенов для указанного идентификатора. */
    private void assertLogin(String identifier) {
        assertThat(service.login(new LoginRequest(identifier, PASSWORD)))
            .isEqualTo(new LoginResponse("access", "Bearer", "refresh"));
        verify(encoder).matches(PASSWORD, account.getPasswordHash());
        verifyPrincipal();
        verify(tokens).issue(42L);
    }

    /** Проверяет, что access-JWT выпущен для email-принципала с ролью ROLE_USER. */
    private void verifyPrincipal() {
        verify(jwt).generateAccessToken(argThat(details ->
            EMAIL.equals(details.getUsername()) && details.getAuthorities().stream()
                .anyMatch(a -> "ROLE_USER".equals(a.getAuthority()))), eq(42L));
    }

    /** Проверяет, что совпадение чужого username с email не перенаправляет токены другому аккаунту. */
    @Test
    void anotherUsernameMatchingThePrincipalEmailCannotRedirectTokens() {
        var other = account(99L, "other@example.com", EMAIL);
        when(users.findByUsername(EMAIL)).thenReturn(Optional.of(other));
        assertLogin(NAME);
        verifyNoMoreInteractions(jwt, tokens);
    }

    /** Проверяет, что при неверном пароле или неизвестном идентификаторе токены не выпускаются. */
    @ParameterizedTest
    @ValueSource(strings = {NAME, EMAIL, "unknown", "unknown@example.com"})
    void invalidCredentialsNeverIssueTokens(String identifier) {
        assertThatThrownBy(() -> service.login(new LoginRequest(identifier, "wrong-password")))
            .isInstanceOf(BadCredentialsException.class);
        verifyNoInteractions(jwt, tokens);
    }

    /** Проверяет, что исчезновение аккаунта во время аутентификации не приводит к выдаче токенов. */
    @Test
    void lostAccountDuringLoginCannotReceiveTokens() {
        when(users.findByUsername(NAME)).thenReturn(Optional.of(account)).thenReturn(Optional.empty());
        when(users.findByEmail(EMAIL)).thenReturn(Optional.empty());
        when(users.findById(42L)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.login(new LoginRequest(NAME, PASSWORD)))
            .isInstanceOf(UsernameNotFoundException.class);
        verifyNoInteractions(jwt, tokens);
    }

    /** Проверяет ротацию refresh-токена для исходного пользователя и выдачу нового access-JWT. */
    @Test
    void rotatesForTheOriginalUser() {
        when(tokens.rotate("old")).thenReturn(new RefreshTokenService.Rotation(42L, UUID.randomUUID(), "new"));
        assertThat(service.refresh("old")).isEqualTo(new LoginResponse("access", "Bearer", "new"));
        verifyPrincipal();
        verify(tokens).rotate("old");
        verifyNoMoreInteractions(tokens);
    }

    /** Проверяет отказ в refresh, если владелец токена был удалён. */
    @Test
    void deletedAccountCannotRefresh() {
        when(tokens.rotate("old")).thenReturn(new RefreshTokenService.Rotation(99L, UUID.randomUUID(), "new"));
        assertThatThrownBy(() -> service.refresh("old")).isInstanceOf(InvalidRefreshTokenException.class);
        verifyNoInteractions(jwt);
    }

    /** Проверяет, что logout отзывает только переданную семью refresh-токенов. */
    @Test
    void logoutRevokesOnlyThePresentedFamily() {
        service.logout("current");
        verify(tokens).revokeFamily("current");
        verifyNoMoreInteractions(tokens);
        verifyNoInteractions(jwt);
    }
}
