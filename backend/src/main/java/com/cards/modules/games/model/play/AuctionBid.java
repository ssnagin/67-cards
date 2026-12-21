package com.cards.modules.games.model.play;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.UUID;

/**
 * Принятая ставка в раунде аукциона (таблица game_auction_bids).
 * Используется AuctionMode для определения текущего лидера лота и его победителя:
 * ставки сортируются по убыванию суммы, затем по времени принятия и id, и первая строка — лидер.
 * Ключевой инвариант: ставка действует, пока игрок активен в сессии (не вышел и не исключён),
 * а id ставки служит ключом идемпотентности команды на ставку.
 *
 * @param id уникальный идентификатор ставки; одновременно ключ идемпотентности команды
 * @param playerId идентификатор игрока, сделавшего ставку
 * @param playerName имя игрока для отображения в списке ставок
 * @param playerAvatar аватар игрока; может быть null, подставляется через AvatarRegistry при чтении
 * @param amount сумма ставки в баллах; не ниже минимальной следующей ставки и не выше баланса игрока
 * @param acceptedAt момент принятия ставки (UTC); используется как критерий сортировки при равных суммах
 */
@Schema(description = "Принятая ставка в раунде аукциона (таблица game_auction_bids). Используется AuctionMode для определения текущего лидера лота и его победителя: ставки сортируются по убыванию суммы, затем по времени принятия и id, и первая строка — лидер. Ключевой инвариант: ставка действует, пока игрок активен в сессии (не вышел и не исключён), а id ставки служит ключом идемпотентности команды на ставку.")
public record AuctionBid(@Schema(description = "уникальный идентификатор ставки; одновременно ключ идемпотентности команды", example = "550e8400-e29b-41d4-a716-446655440000") UUID id, @Schema(description = "идентификатор игрока, сделавшего ставку", example = "550e8400-e29b-41d4-a716-446655440000") UUID playerId, @Schema(description = "имя игрока для отображения в списке ставок", example = "Мария") String playerName, @Schema(description = "аватар игрока; может быть null, подставляется через AvatarRegistry при чтении", example = "avatar-05") String playerAvatar, @Schema(description = "сумма ставки в баллах; не ниже минимальной следующей ставки и не выше баланса игрока", example = "100") long amount, @Schema(description = "момент принятия ставки (UTC); используется как критерий сортировки при равных суммах", example = "2026-12-21T12:00:00Z") java.time.Instant acceptedAt) {
    /**
     * Упрощённый конструктор без аватара игрока.
     * Аватар в записи о ставке не хранится и подставляется из AvatarRegistry при чтении списка ставок.
     *
     * @param id уникальный идентификатор ставки; одновременно ключ идемпотентности команды
     * @param playerId идентификатор игрока, сделавшего ставку
     * @param playerName имя игрока
     * @param amount сумма ставки в баллах
     * @param acceptedAt момент принятия ставки (UTC)
     */
    public AuctionBid(UUID id, UUID playerId, String playerName, long amount, java.time.Instant acceptedAt) {
        this(id, playerId, playerName, null, amount, acceptedAt);
    }
}
