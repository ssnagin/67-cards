package com.cards.modules.games.model.play;

import java.util.UUID;

/**
 * Лот, выставляемый на аукционе этапа (рабочая модель чтения таблицы event_version_auction_lots).
 * Передаётся клиенту в составе AuctionState при открытии соответствующего раунда аукциона.
 * Ключевой инвариант: startPrice задаёт минимальную первую ставку, а победитель лота определяется
 * самой высокой принятой ставкой среди активных участников сессии.
 *
 * @param id уникальный идентификатор лота
 * @param title название лота (до 200 символов)
 * @param description описание лота
 * @param reward текст, описывающий приз, который получает победитель
 * @param startPrice стартовая цена в баллах; первая ставка должна быть не меньше неё
 * @param imageId идентификатор изображения лота; null, если изображение не задано
 */
public record AuctionLot(UUID id, String title, String description, String reward, long startPrice, UUID imageId) {}
