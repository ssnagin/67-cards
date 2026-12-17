package com.cards.modules.accounts.profile;

import com.cards.modules.accounts.persistence.UserRepository;
import com.cards.modules.accounts.persistence.Users;

import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.cards.modules.accounts.auth.RefreshTokenService;
import com.cards.modules.content.deck.DeckService;
import com.cards.commons.web.NotFoundException;

import lombok.RequiredArgsConstructor;
import java.nio.CharBuffer;

@Service
@RequiredArgsConstructor
public class UserService {
    private final UserRepository userRepository;
    private final DeckService deckService;
    private final PasswordEncoder passwordEncoder;
    private final RefreshTokenService refreshTokens;

    @Transactional(readOnly = true)
    public Users getById(Long userId) {
        return userRepository.findById(userId)
            .orElseThrow(() -> new NotFoundException("Пользователь не найден: " + userId));
    }

    @Transactional
    public Users updateProfile(Long userId, UpdateProfileRequest request) {
      try {
        Users user = getById(userId);

        String newEmail = request.email();

        boolean emailChanged = newEmail != null && !newEmail.isBlank() && !newEmail.equals(user.getEmail());

        boolean passwordChanged = request.password() != null && !CharBuffer.wrap(request.password()).chars().allMatch(Character::isWhitespace);

        if (
                (emailChanged || passwordChanged)
                        && (request.currentPassword() == null || user.getPasswordHash() == null
                || !passwordEncoder.matches(CharBuffer.wrap(request.currentPassword()), user.getPasswordHash()))
        ) {
            throw new IllegalArgumentException("Неверный текущий пароль");
        }


        if (request.username() != null || request.description() != null) {
            String username = request.username() == null ? user.getUsername() : request.username().strip();

            if (username.isBlank())
                throw new IllegalArgumentException("Введите имя пользователя");

            user.changeProfile(username, request.description() == null ? user.getDescription() : request.description().strip());
        }

        // @Email считает пустую строку корректной, поэтому "не передано" и "пусто" обрабатываем одинаково.


        if (emailChanged) {
            if (userRepository.existsByEmail(newEmail)) {
                throw new IllegalArgumentException("Этот адрес уже зарегистрирован");
            }
            user.changeEmail(newEmail);
        }
        if (passwordChanged) {
            user.changePasswordHash(passwordEncoder.encode(CharBuffer.wrap(request.password())));
            // All existing sessions become invalid after a password change.
            refreshTokens.revokeAllForUser(userId);
        }

        return userRepository.save(user);
      } finally {
        request.clearPasswords();
      }
    }

    /**
     * Удаляет аккаунт и его материалы. Токены устройств при этом не отзываются:
     * хранилище токенов ещё не реализовано.
     */
    @Transactional
    public void deleteAccount(Long userId) {
        Users user = getById(userId);

        deckService.deleteOwnedContent(userId);
        userRepository.delete(user);
    }
}
