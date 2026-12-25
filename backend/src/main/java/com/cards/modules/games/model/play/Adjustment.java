package com.cards.modules.games.model.play;

import io.swagger.v3.oas.annotations.media.Schema;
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
@Schema(description = "Ручная корректировка игрового баланса игрока внутри сессии. Создаётся, когда владелец сессии меняет баланс игрока из панели ведущего (PlayService.adjust), и возвращается списком методом истории PlayService.adjustments. Ключевые инварианты: сумма ненулевая и ограничена диапазоном ±1 000 000 000, причина непустая и не длиннее 500 символов, id (commandId) обеспечивает идемпотентность операции.")
public record Adjustment(@Schema(description = "уникальный идентификатор корректировки; одновременно ключ идемпотентности команды", example = "550e8400-e29b-41d4-a716-446655440000") UUID id, @Schema(description = "идентификатор игрока, чей баланс корректируется", example = "550e8400-e29b-41d4-a716-446655440000") UUID playerId, @Schema(description = "имя игрока для отображения в истории корректировок", example = "Мария") String playerName, @Schema(description = "аватар игрока; может быть null, подставляется через AvatarRegistry при чтении", example = "avatar-05") String playerAvatar, @Schema(description = "идентификатор владельца сессии, выполнившего корректировку", example = "100") long authorId, @Schema(description = "знаковая сумма баллов: положительная — начисление, отрицательная — списание", example = "100") long amount, @Schema(description = "причина корректировки; непустой текст до 500 символов", example = "Бонус за активность") String reason, @Schema(description = "момент создания корректировки (UTC)", example = "2026-12-21T12:00:00Z") Instant createdAt) {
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
