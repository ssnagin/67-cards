package com.cards.modules.games.model.play;

import io.swagger.v3.oas.annotations.media.Schema;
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
@Schema(description = "Запись игрока в таблице сессии (лидерборде). Формируется PlayViewReader из снимка текущей транзакции и вкладывается в View. Записи отсортированы по убыванию баланса.")
public record PlayerScore(@Schema(description = "идентификатор игрока", example = "550e8400-e29b-41d4-a716-446655440000") UUID id, @Schema(description = "имя игрока", example = "Мария") String name, @Schema(description = "выбранный игроком аватар (AvatarRegistry); может быть null, если не выбран", example = "avatar-05") String avatar, @Schema(description = "суммарный баланс игрока в игровых баллах", example = "1000") long balance, @Schema(description = "изменение счёта за текущий раунд; отлично от 0 только в фазе RESULT, иначе 0", example = "150") long change) {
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
