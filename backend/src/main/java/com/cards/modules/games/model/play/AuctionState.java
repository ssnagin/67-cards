package com.cards.modules.games.model.play;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Снимок состояния экрана аукциона, отдаваемый ведущему (AuctionMode.auctionHost) и игрокам
 * (auctionGuest, auctionBid, auctionClose). Содержит текущий раунд, лот, лидера торгов
 * и минимальную следующую ставку.
 * Ключевые инварианты: currentBid и поля лидера равны null, если принятых ставок ещё нет;
 * поля победителя равны null до закрытия раунда; поля наблюдателя (myBid, balance) равны null для ведущего.
 *
 * @param roundId идентификатор раунда аукциона (game_rounds)
 * @param phase фаза раунда: PREPARING (до открытия торгов), OPEN (торги идут), RESULT (раунд завершён)
 * @param lot лот, выставляемый в текущем раунде аукциона
 * @param currentBid сумма самой высокой принятой ставки в баллах; null, если ставок ещё нет
 * @param leaderId идентификатор текущего лидера — автора самой высокой ставки; null, если ставок нет
 * @param leaderName имя текущего лидера; null, если ставок нет
 * @param leaderAvatar аватар текущего лидера; null, если ставок нет
 * @param minimumBid минимальная следующая ставка в баллах с учётом шага и типа шага (LINEAR или EXPONENTIAL)
 * @param opensAt момент открытия раунда (UTC)
 * @param deadline крайний срок торгов (UTC); null в режиме HOST, когда раунд закрывается ведущим вручную
 * @param closeMode режим закрытия торгов: TIMED (по времени, продлевается ставками) или HOST (вручную ведущим)
 * @param winnerId идентификатор победителя лота; null до закрытия раунда или если ставок не было
 * @param winnerName имя победителя; null до закрытия раунда или если ставок не было
 * @param winnerAvatar аватар победителя; null до закрытия раунда или если ставок не было
 * @param winningBid выигрышная ставка в баллах; null, если победителя нет
 * @param viewerId идентификатор игрока, для которого построен снимок; null для ведущего
 * @param myBid самая высокая ставка наблюдателя в этом раунде; null для ведущего или если игрок не ставил
 * @param balance текущий баланс баллов наблюдателя; null для ведущего
 * @param bids список активных ставок, отсортированный по убыванию суммы; пустой для ведущего
 * @param serverNow текущее время сервера (UTC) для синхронизации таймера на клиенте
 */
public record AuctionState(UUID roundId, String phase, AuctionLot lot, Long currentBid, UUID leaderId,
                               String leaderName, String leaderAvatar, long minimumBid, Instant opensAt, Instant deadline, String closeMode,
                               UUID winnerId, String winnerName, String winnerAvatar, Long winningBid, UUID viewerId, Long myBid,
                               Long balance, List<AuctionBid> bids, Instant serverNow) {}
