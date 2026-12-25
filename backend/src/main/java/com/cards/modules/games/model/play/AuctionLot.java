package com.cards.modules.games.model.play;

import io.swagger.v3.oas.annotations.media.Schema;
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
@Schema(description = "Лот, выставляемый на аукционе этапа (рабочая модель чтения таблицы event_version_auction_lots). Передаётся клиенту в составе AuctionState при открытии соответствующего раунда аукциона. Ключевой инвариант: startPrice задаёт минимальную первую ставку, а победитель лота определяется самой высокой принятой ставкой среди активных участников сессии.")
public record AuctionLot(@Schema(description = "уникальный идентификатор лота", example = "550e8400-e29b-41d4-a716-446655440000") UUID id, @Schema(description = "название лота (до 200 символов)", example = "История России") String title, @Schema(description = "описание лота", example = "Вопросы по истории России XX века") String description, @Schema(description = "текст, описывающий приз, который получает победитель", example = "Золотая медаль") String reward, @Schema(description = "стартовая цена в баллах; первая ставка должна быть не меньше неё", example = "100") long startPrice, @Schema(description = "идентификатор изображения лота; null, если изображение не задано", example = "550e8400-e29b-41d4-a716-446655440000") UUID imageId) {}
