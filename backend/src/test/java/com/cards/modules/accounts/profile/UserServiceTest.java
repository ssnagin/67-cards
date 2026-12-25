package com.cards.modules.accounts.profile;

import com.cards.modules.accounts.persistence.Role;
import com.cards.modules.accounts.persistence.UserRepository;
import com.cards.modules.accounts.persistence.Users;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.password.PasswordEncoder;

import com.cards.modules.content.deck.DeckService;

/**
 * Проверки обновления профиля без запуска БД.
 * Пустые строки должны означать "поле не передано", а не затирать данные.
 */
@ExtendWith(MockitoExtension.class)
/**
 * Модульные тесты UserService: обновление полей профиля, подтверждение текущим
 * паролем, очистка char[] и каскадное удаление контента перед аккаунтом.
 */
class UserServiceTest {

    @Mock
    private UserRepository userRepository;

    @Mock
    private DeckService deckService;

    @Mock
    private PasswordEncoder passwordEncoder;

    @Mock
    private com.cards.modules.accounts.auth.RefreshTokenService refreshTokenService;

    @InjectMocks
    private UserService userService;

    /** Проверяет, что пустые/пробельные email и пароль трактуются как «не передано». */
    @Test
    void blankEmailAndPasswordAreIgnored() {
        Users user = user("user@example.com", "old-hash");
        when(userRepository.findById(1L)).thenReturn(Optional.of(user));
        when(userRepository.save(user)).thenReturn(user);

        userService.updateProfile(1L, request("   ", "  ", null, null, null));

        assertEquals("user@example.com", user.getEmail());
        assertEquals("old-hash", user.getPasswordHash());
        verify(userRepository, never()).existsByEmail(anyString());
        verify(passwordEncoder, never()).encode(anyString());
    }

    /** Проверяет смену email после проверки уникальности и текущего пароля. */
    @Test
    void validEmailIsChangedAfterUniquenessCheck() {
        Users user = user("old@example.com", "hash");
        when(userRepository.findById(1L)).thenReturn(Optional.of(user));
        when(userRepository.existsByEmail("new@example.com")).thenReturn(false);
        when(passwordEncoder.matches(argThat(value -> value.toString().equals("current")), eq("hash"))).thenReturn(true);
        when(userRepository.save(user)).thenReturn(user);

        userService.updateProfile(1L, request("new@example.com", null, null, null, "current"));

        assertEquals("new@example.com", user.getEmail());
        verify(userRepository).existsByEmail("new@example.com");
    }

    /** Проверяет отказ и сохранение старого email при занятом новом адресе. */
    @Test
    void duplicateEmailIsRejected() {
        Users user = user("old@example.com", "hash");
        when(userRepository.findById(1L)).thenReturn(Optional.of(user));
        when(userRepository.existsByEmail("taken@example.com")).thenReturn(true);
        when(passwordEncoder.matches(argThat(value -> value.toString().equals("current")), eq("hash"))).thenReturn(true);

        assertThrows(IllegalArgumentException.class,
            () -> userService.updateProfile(1L, request("taken@example.com", null, null, null, "current")));

        assertEquals("old@example.com", user.getEmail());
        verify(userRepository, never()).save(any());
    }

    /** Проверяет хеширование нового пароля перед сохранением пользователя. */
    @Test
    void passwordIsHashedBeforeSaving() {
        Users user = user("user@example.com", "old-hash");
        when(userRepository.findById(1L)).thenReturn(Optional.of(user));
        when(passwordEncoder.encode(argThat(value -> value.toString().equals("password123")))).thenReturn("new-hash");
        when(passwordEncoder.matches(argThat(value -> value.toString().equals("current")), eq("old-hash"))).thenReturn(true);
        when(userRepository.save(user)).thenReturn(user);

        userService.updateProfile(1L, request(null, "password123", null, null, "current"));

        assertEquals("new-hash", user.getPasswordHash());
    }

    /** Проверяет затирание массивов нового и текущего пароля при успехе и при ошибке. */
    @Test
    void clearsPasswordArraysAfterSuccessAndFailure() {
        Users user = user("user@example.com", "old-hash");
        when(userRepository.findById(1L)).thenReturn(Optional.of(user));
        when(passwordEncoder.matches(any(), eq("old-hash"))).thenReturn(true);
        when(passwordEncoder.encode(any())).thenReturn("new-hash");
        when(userRepository.save(user)).thenReturn(user);
        char[] password = "password123".toCharArray();
        char[] current = "current".toCharArray();
        userService.updateProfile(1L, new UpdateProfileRequest(null, password, null, null, current));
        assertArrayEquals(new char[password.length], password);
        assertArrayEquals(new char[current.length], current);

        char[] rejected = "another123".toCharArray();
        char[] wrong = "bad".toCharArray();
        assertThrows(IllegalArgumentException.class, () -> userService.updateProfile(1L,
            new UpdateProfileRequest(null, rejected, null, null, wrong)));
        assertArrayEquals(new char[rejected.length], rejected);
        assertArrayEquals(new char[wrong.length], wrong);
    }

    /** Проверяет обновление имени и описания и очистку описания без подтверждения паролем. */
    @Test
    void descriptionCanBeUpdatedAndClearedWithoutPassword() {
        Users user = user("user@example.com", "hash");
        when(userRepository.findById(1L)).thenReturn(Optional.of(user));
        when(userRepository.save(user)).thenReturn(user);
        userService.updateProfile(1L, request(null, null, " Имя ", " О себе ", null));
        assertEquals("Имя", user.getUsername());
        assertEquals("О себе", user.getDescription());
        userService.updateProfile(1L, request(null, null, null, "", null));
        assertEquals("", user.getDescription());
    }

    /** Проверяет отказ при смене email или пароля без текущего пароля. */
    @Test
    void rejectsChangingEmailOrPasswordWithoutCurrentPassword() {
        Users user = user("user@example.com", "hash");
        when(userRepository.findById(1L)).thenReturn(Optional.of(user));
        assertThrows(IllegalArgumentException.class, () -> userService.updateProfile(1L,
            request("new@example.com", null, null, null, null)));
        assertEquals("user@example.com", user.getEmail());
        verify(userRepository, never()).save(any());
    }

    /** Проверяет порядок удаления: сначала контент в MongoDB, затем строка пользователя в PostgreSQL. */
    @Test
    void deletesOwnedContentBeforeDeletingAccount() {
        Users user = user("user@example.com", "hash");
        when(userRepository.findById(1L)).thenReturn(Optional.of(user));

        userService.deleteAccount(1L);

        var order = inOrder(deckService, userRepository);
        order.verify(deckService).deleteOwnedContent(1L);
        order.verify(userRepository).delete(user);
    }

    /**
     * Собирает запрос обновления профиля, преобразуя строковые пароли в char[].
     *
     * @param email новый email или null
     * @param password новый пароль или null
     * @param username новый никнейм или null
     * @param description новое описание или null
     * @param currentPassword текущий пароль или null
     * @return запрос для UserService.updateProfile
     */
    private static UpdateProfileRequest request(String email, String password, String username, String description, String currentPassword) {
        return new UpdateProfileRequest(email, password == null ? null : password.toCharArray(), username, description,
            currentPassword == null ? null : currentPassword.toCharArray());
    }

    /**
     * Создаёт тестового пользователя с ролью USER.
     *
     * @param email email пользователя
     * @param passwordHash хеш пароля
     * @return сущность пользователя для мока
     */
    private static Users user(String email, String passwordHash) {
        // После появления username в модели конструктор требует и его.
        return new Users(email, "testuser", passwordHash, Role.USER);
    }
}
