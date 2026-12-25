package com.cards.modules.accounts.auth;

import com.cards.modules.accounts.persistence.Role;
import com.cards.modules.accounts.persistence.UserRepository;
import com.cards.modules.accounts.persistence.Users;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.sql.SQLException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
/**
 * Модульные тесты регистрации в AuthService: обрезка имени, хеширование пароля,
 * проверки уникальности email/username и обработка SQL-гонок без запуска БД.
 */
class AuthServiceTest {
    private static final RegisterRequest REQUEST =
        new RegisterRequest("maria@example.com", "  Мария  ", "Abcdef12");

    @Mock
    private UserRepository userRepository;
    @Mock
    private PasswordEncoder passwordEncoder;
    @Mock
    private AuthenticationManager authenticationManager;
    @Mock
    private JwtService jwtService;
    @Mock
    private RefreshTokenService refreshTokenService;
    @Mock
    private CustomUserDetailsService userDetailsService;
    @InjectMocks
    private AuthService authService;

    /** Проверяет успешную регистрацию: имя обрезано, пароль захеширован, роль USER, токены не выдаются. */
    @Test
    void registersUserWithTrimmedNameAndEncodedPassword() {
        when(passwordEncoder.encode(REQUEST.password())).thenReturn("encoded-password");

        assertThat(authService.register(REQUEST).status()).isEqualTo(Status.OK);

        var savedUser = ArgumentCaptor.forClass(Users.class);
        verify(userRepository).existsByEmail(REQUEST.email());
        verify(passwordEncoder).encode(REQUEST.password());
        verify(userRepository).save(savedUser.capture());
        assertThat(savedUser.getValue()).satisfies(user -> {
            assertThat(user.getEmail()).isEqualTo(REQUEST.email());
            assertThat(user.getUsername()).isEqualTo("Мария");
            assertThat(user.getPasswordHash()).isEqualTo("encoded-password");
            assertThat(user.getRole()).isEqualTo(Role.USER);
        });
        verifyNoInteractions(authenticationManager, jwtService);
    }

    /** Проверяет отказ при занятом email до хеширования пароля и сохранения. */
    @Test
    void rejectsExistingEmailBeforeEncodingOrSaving() {
        when(userRepository.existsByEmail(REQUEST.email())).thenReturn(true);

        assertThatThrownBy(() -> authService.register(REQUEST))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessage("Этот адрес уже зарегистрирован");

        verifyNoInteractions(passwordEncoder);
        verify(userRepository, never()).save(any(Users.class));
    }

    /** Проверяет преобразование гонки уникальности email (SQLState 23505) в понятное сообщение. */
    @Test
    void reportsEmailOccupiedByConcurrentRegistration() {
        var failure = new DataIntegrityViolationException("unique constraint", new SQLException("duplicate", "23505"));
        when(userRepository.existsByEmail(REQUEST.email())).thenReturn(false, true);
        when(passwordEncoder.encode(REQUEST.password())).thenReturn("encoded-password");
        when(userRepository.save(any(Users.class))).thenThrow(failure);

        assertThatThrownBy(() -> authService.register(REQUEST))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessage("Этот адрес уже зарегистрирован")
            .hasCause(failure);
    }

    /** Проверяет, что нарушение другого уникального ограничения пробрасывается без подмены текста. */
    @Test
    void propagatesUnrelatedUniqueConstraintViolation() {
        var failure = new DataIntegrityViolationException("unique constraint", new SQLException("duplicate", "23505"));
        when(passwordEncoder.encode(REQUEST.password())).thenReturn("encoded-password");
        when(userRepository.save(any(Users.class))).thenThrow(failure);

        assertThatThrownBy(() -> authService.register(REQUEST)).isSameAs(failure);
    }

    /** Проверяет, что прочие ошибки сохранения пробрасываются и email повторно не проверяется. */
    @Test
    void propagatesOtherSaveFailuresWithoutRecheckingEmail() {
        var failure = new DataIntegrityViolationException("invalid data", new SQLException("not null", "23502"));
        when(passwordEncoder.encode(REQUEST.password())).thenReturn("encoded-password");
        when(userRepository.save(any(Users.class))).thenThrow(failure);

        assertThatThrownBy(() -> authService.register(REQUEST)).isSameAs(failure);
        verify(userRepository).existsByEmail(REQUEST.email());
    }

    /** Проверяет, что DataIntegrityViolationException без SQL-причины не оборачивается в IllegalArgumentException. */
    @Test
    void preservesNonSqlIntegrityErrors() {
        var failure = new DataIntegrityViolationException("mapping failure");
        when(userRepository.save(any(Users.class))).thenThrow(failure);
        assertThatThrownBy(() -> authService.register(REQUEST)).isSameAs(failure);
    }

    /** Проверяет отказ при занятом имени после обрезки пробелов до сохранения пользователя. */
    @Test
    void rejectsTakenTrimmedUsernameBeforeSaving() {
        when(userRepository.existsByUsername("Мария")).thenReturn(true);
        assertThatThrownBy(() -> authService.register(REQUEST))
            .isInstanceOf(IllegalArgumentException.class);
        verify(userRepository, never()).save(any(Users.class));
    }
}
