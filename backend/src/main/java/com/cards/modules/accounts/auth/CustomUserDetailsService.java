package com.cards.modules.accounts.auth;

import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;

import com.cards.modules.accounts.persistence.UserRepository;
import com.cards.modules.accounts.persistence.Users;

/**
 * Поиск пользователя для Spring Security: по строке входа аккаунт ищется
 * сначала по email, затем по username (email приоритетнее, чтобы вход по
 * email не перехватывал чужой аккаунт с таким же никнеймом). Возвращает
 * {@link AccountPrincipal} с хешем пароля, ролью и идентификатором.
 */
@Service
public class CustomUserDetailsService  implements UserDetailsService{

  private final UserRepository userRepository;

  /**
   * Создаёт сервис загрузки пользователей для Spring Security.
   *
   * @param userRepository репозиторий пользователей
   */
  public CustomUserDetailsService(UserRepository userRepository){
    this.userRepository = userRepository;
  }

  /**
   * Ищет пользователя по email или username и оборачивает его в principal.
   *
   * @param identifier email или username, введённый при входе
   * @return principal с хешем пароля и authority вида ROLE_*
   * @throws UsernameNotFoundException если пользователь с таким email/username не найден
   */
  @Override
  public UserDetails loadUserByUsername(String identifier) {
    // Preserve email login when another account has the same string as its username.
    Users user = userRepository.findByEmail(identifier)
        .or(() -> userRepository.findByUsername(identifier))
        .orElseThrow(() -> new UsernameNotFoundException("Пользователь не найден"));
    return principal(user);
  }

  /**
   * Оборачивает сохранённого пользователя в principal. Используется Spring
   * Security при аутентификации и при обновлении сессии (AuthService.refresh).
   *
   * @param user пользователь из БД
   * @return principal для Spring Security
   */
  UserDetails principal(Users user) {
    return new AccountPrincipal(user);
  }

  // Carry the identity whose password Spring checked, even if a login changes.
  /**
   * Principal аутентифицированного пользователя с сохранённым users.id.
   * Хранит идентификатор отдельно, чтобы смена email не меняла владельца токена.
   */
  static final class AccountPrincipal extends org.springframework.security.core.userdetails.User {
    final Long userId;

    /**
     * Создаёт principal из сущности пользователя.
     *
     * @param user пользователь: email становится именем principal,
     *             хеш пароля используется для проверки, роль преобразуется
     *             в authority "ROLE_" + имя роли, идентификатор сохраняется
     *             в поле userId для выдачи JWT
     */
    AccountPrincipal(Users user) {
      super(user.getEmail(), user.getPasswordHash(),
          org.springframework.security.core.authority.AuthorityUtils.createAuthorityList(
              "ROLE_" + user.getRole().name()));
      userId = user.getId();
    }
  }
}
