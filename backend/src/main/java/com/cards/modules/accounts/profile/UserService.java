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

/**
 * Сервис профиля: чтение пользователя, изменение учётных данных и удаление
 * аккаунта. При смене email или пароля требуется подтверждение текущим паролем;
 * при смене пароля новый хеш сохраняется, а все refresh-токены пользователя
 * отзываются ({@link RefreshTokenService#revokeAllForUser(Long)}), поэтому
 * существующие сессии становятся недействительными. Массивы паролей запроса
 * очищаются после обработки в блоке finally.
 */
@Service
@RequiredArgsConstructor
public class UserService {
    private final UserRepository userRepository;
    private final DeckService deckService;
    private final PasswordEncoder passwordEncoder;
    private final RefreshTokenService refreshTokens;

    /**
     * Находит пользователя по идентификатору.
     *
     * @param userId идентификатор пользователя
     * @return найденная сущность пользователя
     * @throws NotFoundException если пользователь с таким идентификатором не найден
     */
    @Transactional(readOnly = true)
    public Users getById(Long userId) {
        return userRepository.findById(userId)
            .orElseThrow(() -> new NotFoundException("Пользователь не найден: " + userId));
    }

    /**
     * Обновляет профиль пользователя. Если меняются email или пароль,
     * требуется верный текущий пароль ({@code currentPassword}) — иначе
     * выбрасывается {@link IllegalArgumentException}. Никнейм и описание
     * обрезаются пробелами по краям, пустой никнейм отклоняется. Пароль,
     * состоящий только из пробелов, считается не переданным. При смене email
     * проверяется уникальность адреса; при смене пароля новый пароль хэшируется
     * {@link PasswordEncoder}, а все refresh-токены пользователя отзываются,
     * то есть существующие сессии становятся недействительными. Массивы паролей
     * очищаются в блоке finally при любой ветке выполнения, включая ошибки.
     *
     * @param userId  идентификатор изменяемого пользователя
     * @param request новые значения полей профиля; {@code null}-поле означает,
     *                что соответствующий атрибут не изменяется
     * @return сохранённая сущность пользователя с обновлёнными данными
     * @throws NotFoundException         если пользователь с {@code userId} не найден
     * @throws IllegalArgumentException если текущий пароль неверен, никнейм пуст
     *                                  или новый email уже зарегистрирован
     */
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
     * Удаляет аккаунт и принадлежащие ему материалы. Коллекции и связанные
     * карточки с категориями удаляются через {@link DeckService}; строки
     * refresh-токенов удаляются внешним ключом {@code ON DELETE CASCADE} при
     * удалении пользователя. Файлы медиа из внешнего хранилища этим методом
     * автоматически не удаляются.
     *
     * @param userId идентификатор удаляемого пользователя
     * @throws NotFoundException если пользователь не найден
     */
    @Transactional
    public void deleteAccount(Long userId) {
        Users user = getById(userId);

        deckService.deleteOwnedContent(userId);
        userRepository.delete(user);
    }
}
