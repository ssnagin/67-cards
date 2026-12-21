package com.cards.modules.games.model.play;

import java.time.Instant;
import java.util.UUID;

/**
 * Ручная корректировка игрового баланса игрока внутри сессии.
 * Создаётся, когда владелец сессии меняет баланс игрока из панели ведущего (PlayService.adjust),
 * и возвращается списком методом истории PlayService.adjustments.
 * Ключевые инварианты: сумма ненулевая и ограничена диапазоном ±1 000 000 000,
 * причина непустая и не длиннее 500 символов, id (commandId) обеспечивает идемпотентность операции.
 *
 * @param id уникальный идентификатор корректировки; одновременно ключ идемпотентности команды
 * @param playerId идентификатор игрока, чей баланс корректируется
 * @param playerName имя игрока для отображения в истории корректировок
 * @param playerAvatar аватар игрока; может быть null, подставляется через AvatarRegistry при чтении
 * @param authorId идентификатор владельца сессии, выполнившего корректировку
 * @param amount знаковая сумма баллов: положительная — начисление, отрицательная — списание
 * @param reason причина корректировки; непустой текст до 500 символов
 * @param createdAt момент создания корректировки (UTC)
 */
public record Adjustment(UUID id, UUID playerId, String playerName, String playerAvatar, long authorId, long amount, String reason, Instant createdAt) {
    /**
     * Упрощённый конструктор без аватара игрока.
     * Аватар в записи о корректировке не хранится и подставляется из AvatarRegistry при чтении истории.
     *
     * @param id уникальный идентификатор корректировки; одновременно ключ идемпотентности команды
     * @param playerId идентификатор игрока, чей баланс корректируется
     * @param playerName имя игрока
     * @param authorId идентификатор владельца сессии, выполнившего корректировку
     * @param amount знаковая сумма баллов: положительная — начисление, отрицательная — списание
     * @param reason причина корректировки
     * @param createdAt момент создания корректировки (UTC)
     */
    public Adjustment(UUID id, UUID playerId, String playerName, long authorId, long amount, String reason, Instant createdAt) {
        this(id, playerId, playerName, null, authorId, amount, reason, createdAt);
    }
}
