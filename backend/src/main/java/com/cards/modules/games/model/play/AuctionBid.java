package com.cards.modules.games.model.play;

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
public record AuctionBid(UUID id, UUID playerId, String playerName, String playerAvatar, long amount, java.time.Instant acceptedAt) {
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
