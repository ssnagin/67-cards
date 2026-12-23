package com.cards.modules.accounts.persistence;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;

/**
 * Репозиторий пользователей.
 * Даёт базовый CRUD через {@link JpaRepository} и методы поиска/проверки
 * уникальности email и username, которые используются при регистрации и входе.
 */
@Repository 
public interface UserRepository extends JpaRepository<Users,Long>{
  /**
   * Ищет пользователя по email.
   *
   * @param email искомый email
   * @return пользователь, если найден, иначе пустой {@link Optional}
   */
  Optional<Users> findByEmail(String email);
  /**
   * Ищет пользователя по отображаемому имени.
   *
   * @param username искомое имя пользователя
   * @return пользователь, если найден, иначе пустой {@link Optional}
   */
  Optional<Users> findByUsername(String username);

  /**
   * Проверяет, занят ли email (для валидации уникальности при регистрации).
   *
   * @param email проверяемый email
   * @return true, если пользователь с таким email уже существует
   */
  boolean existsByEmail(String email);
  /**
   * Проверяет, занято ли имя пользователя (для валидации уникальности при регистрации).
   *
   * @param username проверяемое имя пользователя
   * @return true, если пользователь с таким username уже существует
   */
  boolean existsByUsername(String username);

}