package com.cards.modules.games.api;

import com.cards.modules.games.model.GameModels;

import com.cards.modules.games.engine.*;

import com.cards.commons.security.CurrentUserId;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/**
 * REST-контроллер управления черновиками игр ({@link GameService}) для
 * эндпоинтов /api/events: список черновиков пользователя, получение, сохранение,
 * удаление и публикация события. Все эндпоинты требуют JWT токен авторизации;
 * права владельца проверяются в сервисном слое.
 */
@RestController
@RequestMapping("/api/events")
@Tag(name = "Игры и события", description = "Управление черновиками игр: создание, редактирование, сохранение и публикация")
@RequiredArgsConstructor
public class GameController {
    private final GameService games;
    private final CurrentUserId currentUser;

    /**
     * Возвращает список черновиков событий, которыми владеет текущий пользователь.
     *
     * @return список черновиков игр
     */
    @GetMapping
    @Operation(summary = "Список черновиков игр", description = "Возвращает список черновиков событий, которыми владеет текущий пользователь. Вызывается клиентом для отображения списка игр в разделе управления. Требует JWT токен авторизации.")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Список черновиков успешно получен"),
        @ApiResponse(responseCode = "401", description = "Пользователь не авторизован")
    })
    @SecurityRequirement(name = "bearerAuth")
    public List<GameModels.Draft> list() {
        return games.list(currentUser.getCurrentUserId());
    }

    /**
     * Удаляет черновик события по идентификатору.
     *
     * @param id идентификатор события
     * @return ответ 204 без тела
     */
    @DeleteMapping("/{id}")
    @Operation(summary = "Удаление черновика события", description = "Удаляет черновик события по идентификатору. Вызывается клиентом при удалении события из списка. Требует JWT токен авторизации и прав владельца события.")
    @ApiResponses({
        @ApiResponse(responseCode = "204", description = "Черновик успешно удален"),
        @ApiResponse(responseCode = "401", description = "Пользователь не авторизован"),
        @ApiResponse(responseCode = "404", description = "Событие не найдено")
    })
    @SecurityRequirement(name = "bearerAuth")
    public ResponseEntity<Void> delete(@Parameter(description = "Идентификатор события", example = "550e8400-e29b-41d4-a716-446655440000") @PathVariable UUID id) { games.delete(id, currentUser.getCurrentUserId()); return ResponseEntity.noContent().build(); }

    /**
     * Возвращает полный черновик события по идентификатору.
     *
     * @param id идентификатор события
     * @return черновик события со стадиями и настройками
     */
    @GetMapping("/{id}")
    @Operation(summary = "Получение черновика события", description = "Возвращает полный черновик события по идентификатору вместе с этапами и настройками. Вызывается клиентом при открытии редактора события. Требует JWT токен авторизации и прав владельца события.")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Черновик успешно получен"),
        @ApiResponse(responseCode = "401", description = "Пользователь не авторизован"),
        @ApiResponse(responseCode = "404", description = "Событие не найдено")
    })
    @SecurityRequirement(name = "bearerAuth")
    public GameModels.Draft get(@Parameter(description = "Идентификатор события", example = "550e8400-e29b-41d4-a716-446655440000") @PathVariable UUID id) {
        return games.get(id, currentUser.getCurrentUserId());
    }

    /**
     * Сохраняет изменения черновика события по номеру ревизии.
     *
     * @param id идентификатор события
     * @param request данные черновика события для сохранения
     * @return сохранённый черновик события
     */
    @PutMapping("/{id}")
    @Operation(summary = "Сохранение черновика события", description = "Сохраняет изменения черновика события по номеру ревизии. Вызывается клиентом при редактировании события в редакторе. При несовпадении ревизии сохраняется последняя версия. Требует JWT токен авторизации и прав владельца события.")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Черновик успешно сохранен"),
        @ApiResponse(responseCode = "400", description = "Некорректные данные запроса"),
        @ApiResponse(responseCode = "401", description = "Пользователь не авторизован"),
        @ApiResponse(responseCode = "404", description = "Событие не найдено"),
        @ApiResponse(responseCode = "409", description = "Конфликт ревизий черновика")
    })
    @SecurityRequirement(name = "bearerAuth")
    @io.swagger.v3.oas.annotations.parameters.RequestBody(description = "Данные черновика события: заголовок, ревизия, стадии, стартовый баланс и настройки", required = true)
    public GameModels.Draft save(@Parameter(description = "Идентификатор события", example = "550e8400-e29b-41d4-a716-446655440000") @PathVariable UUID id, @Valid @RequestBody GameModels.SaveRequest request) {
        return games.save(id, currentUser.getCurrentUserId(), request);
    }

    /**
     * Публикует черновик события, фиксируя текущую ревизию как опубликованную.
     *
     * @param id идентификатор события
     * @param request запрос публикации с ожидаемой ревизией события
     * @return опубликованное событие
     */
    @PostMapping("/{id}/publish")
    @Operation(summary = "Публикация события", description = "Публикует черновик события, фиксируя текущую ревизию как опубликованную. Вызывается клиентом после успешного сохранения всех изменений. При несовпадении ревизии публикация отклоняется. Требует JWT токен авторизации и прав владельца события.")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Событие успешно опубликовано"),
        @ApiResponse(responseCode = "400", description = "Некорректные данные запроса"),
        @ApiResponse(responseCode = "401", description = "Пользователь не авторизован"),
        @ApiResponse(responseCode = "404", description = "Событие не найдено"),
        @ApiResponse(responseCode = "409", description = "Ревизия черновика не совпадает с опубликованной")
    })
    @SecurityRequirement(name = "bearerAuth")
    @io.swagger.v3.oas.annotations.parameters.RequestBody(description = "Запрос публикации: ожидаемая ревизия события", required = true)
    public GameModels.Draft publish(@Parameter(description = "Идентификатор события", example = "550e8400-e29b-41d4-a716-446655440000") @PathVariable UUID id, @Valid @RequestBody GameModels.PublishRequest request) {
        return games.publish(id, currentUser.getCurrentUserId(), request.revision());
    }
}
