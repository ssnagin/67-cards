package com.cards.modules.games.model.play;

import java.util.UUID;

/**
 * Запись игрока в таблице сессии (лидерборде).
 * Формируется {@code PlayViewReader} из снимка текущей транзакции и вкладывается в {@link View}.
 * Записи отсортированы по убыванию баланса.
 *
 * @param id идентификатор игрока
 * @param name имя игрока
 * @param avatar выбранный игроком аватар ({@code AvatarRegistry}); может быть {@code null}, если не выбран
 * @param balance суммарный баланс игрока в игровых баллах
 * @param change изменение счёта за текущий раунд; отлично от 0 только в фазе {@code RESULT}, иначе 0
 */
public record PlayerScore(UUID id, String name, String avatar, long balance, long change) {
    /**
     * Удобный конструктор без аватара: аватар устанавливается в {@code null}.
     *
     * @param id идентификатор игрока
     * @param name имя игрока
     * @param balance суммарный баланс игрока в игровых баллах
     * @param change изменение счёта за текущий раунд
     */
    public PlayerScore(UUID id, String name, long balance, long change) { this(id, name, null, balance, change); }
}
