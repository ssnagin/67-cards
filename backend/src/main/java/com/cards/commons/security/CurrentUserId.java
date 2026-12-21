package com.cards.commons.security;

/**
 * Интерфейс для получения идентификатора текущего аутентифицированного
 * пользователя из security-контекста. Реализация {@code CurrentUserService}
 * читает claim "uid" access JWT (email в subject — только резерв для старых
 * токенов) и возвращает id пользователя; контроллеры используют его вместо
 * повторного разбора токена.
 */
public interface CurrentUserId {
    /**
     * @return идентификатор текущего пользователя; при отсутствии
     *         аутентификации или пользователя — исключение
     */
    Long getCurrentUserId();
}
