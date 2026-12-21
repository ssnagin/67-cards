package com.cards.modules.games.model.play;

import io.swagger.v3.oas.annotations.media.Schema;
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
@Schema(description = "Снимок состояния экрана аукциона, отдаваемый ведущему (AuctionMode.auctionHost) и игрокам (auctionGuest, auctionBid, auctionClose). Содержит текущий раунд, лот, лидера торгов и минимальную следующую ставку. Ключевые инварианты: currentBid и поля лидера равны null, если принятых ставок ещё нет; поля победителя равны null до закрытия раунда; поля наблюдателя (myBid, balance) равны null для ведущего.")
public record AuctionState(@Schema(description = "идентификатор раунда аукциона (game_rounds)", example = "550e8400-e29b-41d4-a716-446655440000") UUID roundId, @Schema(description = "фаза раунда: PREPARING (до открытия торгов), OPEN (торги идут), RESULT (раунд завершён)", example = "OPEN") String phase, @Schema(description = "лот, выставляемый в текущем раунде аукциона") AuctionLot lot, @Schema(description = "сумма самой высокой принятой ставки в баллах; null, если ставок ещё нет", example = "250") Long currentBid, @Schema(description = "идентификатор текущего лидера — автора самой высокой ставки; null, если ставок нет", example = "550e8400-e29b-41d4-a716-446655440000") UUID leaderId,
                               @Schema(description = "имя текущего лидера; null, если ставок нет", example = "Мария") String leaderName, @Schema(description = "аватар текущего лидера; null, если ставок нет", example = "avatar-05") String leaderAvatar, @Schema(description = "минимальная следующая ставка в баллах с учётом шага и типа шага (LINEAR или EXPONENTIAL)", example = "260") long minimumBid, @Schema(description = "момент открытия раунда (UTC)", example = "2026-12-21T12:00:00Z") Instant opensAt, @Schema(description = "крайний срок торгов (UTC); null в режиме HOST, когда раунд закрывается ведущим вручную", example = "2026-12-21T12:00:00Z") Instant deadline, @Schema(description = "режим закрытия торгов: TIMED (по времени, продлевается ставками) или HOST (вручную ведущим)", example = "TIMED") String closeMode,
                               @Schema(description = "идентификатор победителя лота; null до закрытия раунда или если ставок не было", example = "550e8400-e29b-41d4-a716-446655440000") UUID winnerId, @Schema(description = "имя победителя; null до закрытия раунда или если ставок не было", example = "Мария") String winnerName, @Schema(description = "аватар победителя; null до закрытия раунда или если ставок не было", example = "avatar-05") String winnerAvatar, @Schema(description = "выигрышная ставка в баллах; null, если победителя нет", example = "250") Long winningBid, @Schema(description = "идентификатор игрока, для которого построен снимок; null для ведущего", example = "550e8400-e29b-41d4-a716-446655440000") UUID viewerId, @Schema(description = "самая высокая ставка наблюдателя в этом раунде; null для ведущего или если игрок не ставил", example = "150") Long myBid,
                               @Schema(description = "текущий баланс баллов наблюдателя; null для ведущего", example = "1000") Long balance, @Schema(description = "список активных ставок, отсортированный по убыванию суммы; пустой для ведущего") List<AuctionBid> bids, @Schema(description = "текущее время сервера (UTC) для синхронизации таймера на клиенте", example = "2026-12-21T12:00:00Z") Instant serverNow) {}
