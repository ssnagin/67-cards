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

    @Test
    void rejectsChangingEmailOrPasswordWithoutCurrentPassword() {
        Users user = user("user@example.com", "hash");
        when(userRepository.findById(1L)).thenReturn(Optional.of(user));
        assertThrows(IllegalArgumentException.class, () -> userService.updateProfile(1L,
            request("new@example.com", null, null, null, null)));
        assertEquals("user@example.com", user.getEmail());
        verify(userRepository, never()).save(any());
    }

    @Test
    void deletesOwnedContentBeforeDeletingAccount() {
        Users user = user("user@example.com", "hash");
        when(userRepository.findById(1L)).thenReturn(Optional.of(user));

        userService.deleteAccount(1L);

        var order = inOrder(deckService, userRepository);
        order.verify(deckService).deleteOwnedContent(1L);
        order.verify(userRepository).delete(user);
    }

    private static UpdateProfileRequest request(String email, String password, String username, String description, String currentPassword) {
        return new UpdateProfileRequest(email, password == null ? null : password.toCharArray(), username, description,
            currentPassword == null ? null : currentPassword.toCharArray());
    }

    private static Users user(String email, String passwordHash) {
        // После появления username в модели конструктор требует и его.
        return new Users(email, "testuser", passwordHash, Role.USER);
    }
}
