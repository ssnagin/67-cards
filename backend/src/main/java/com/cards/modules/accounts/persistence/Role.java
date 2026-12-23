package com.cards.modules.accounts.persistence;

/**
 * Роль учётной записи пользователя.
 * Определяет уровень доступа к функциям системы и сохраняется в БД как строка
 * (см. {@code @Enumerated(EnumType.STRING)} в {@link Users}).
 */
public enum Role{
  /** Обычный пользователь. */
  USER,
  /** Администратор с расширенными правами. */
  ADMIN
}