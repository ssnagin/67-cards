package com.cards.modules.games.model.play;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.UUID;

/**
 * Ячейка вопроса на игровом поле «Своей игры».
 * Несёт стоимость вопроса и признак того, что он уже был разыгран,
 * и нужна фронтенду для отрисовки поля и отметки сыгранных ячеек.
 *
 * @param id идентификатор вопроса из версии этапа игры
 * @param points стоимость вопроса в очках
 * @param played был ли этот вопрос сыгран в текущей сессии
 */
@Schema(description = "Ячейка вопроса на игровом поле «Своей игры». Несёт стоимость вопроса и признак того, что он уже был разыгран, и нужна фронтенду для отрисовки поля и отметки сыгранных ячеек.")
public record BoardQuestion(@Schema(description = "идентификатор вопроса из версии этапа игры", example = "550e8400-e29b-41d4-a716-446655440000") UUID id, @Schema(description = "стоимость вопроса в очках", example = "100") int points, @Schema(description = "был ли этот вопрос сыгран в текущей сессии", example = "true") boolean played) {}