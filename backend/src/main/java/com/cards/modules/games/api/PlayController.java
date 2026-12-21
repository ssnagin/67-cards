package com.cards.modules.games.api;

import com.cards.modules.games.model.play.*;
import com.cards.modules.games.engine.*;
import com.cards.commons.security.CurrentUserId;
import com.cards.commons.web.GlobalExceptionHandler.ErrorResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.enums.ParameterIn;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Max;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api")
@RequiredArgsConstructor
@Tag(name = "Ход игры (ведущий)", description = "Управление ходом игры со стороны ведущего")
public class PlayController {
    private final PlayService play;
    private final CurrentUserId currentUser;

    public record JeopardySelection(
        @NotNull UUID roundId,
        @NotNull UUID questionId
    ) {}

    public record JeopardyJudgement(
        @NotNull UUID roundId,
        @NotNull Boolean correct,
        UUID respondentId
    ) {}

    public record Next(
        @NotNull UUID roundId
    ) {}

    public record RouletteBetRequest(
        @NotNull UUID roundId,
        @NotNull UUID commandId,
        @NotNull String kind,
        Integer number,
        @Min(1) @Max(1000000) long amount
    ) {}

    public record Choice(
        @NotNull UUID roundId,
        @NotNull @Min(0) Integer option
    ) {}

    public record AnswerChoice(
        @NotNull UUID roundId,
        Integer option,
        List<Integer> options
    ) {
        @jakarta.validation.constraints.AssertTrue
        public boolean isValid() {
            return (options == null && option != null && option >= 0)
                || (option == null && options != null && !options.isEmpty()
                    && options.size() <= 100
                    && options.stream().allMatch(i -> i != null && i >= 0));
        }

        public List<Integer> selected() {
            return options != null ? options : option != null ? List.of(option) : List.of();
        }
    }

    public record Bet(
        @NotNull UUID roundId,
        @NotNull @Min(0) @Max(1) Integer outcome,
        @NotNull @Min(0) Long amount,
        @NotNull @Min(0) Long expectedRevision
    ) {}

    public record AdjustmentRequest(
        @NotNull UUID commandId,
        @NotNull UUID playerId,
        @NotNull Long amount,
        @NotNull String reason
    ) {}

    public record AutoAdvanceRequest(
        @Min(3) @Max(120) Integer seconds,
        @Min(3) @Max(120) Integer delay
    ) {}

    public record AuctionBid(
        @NotNull UUID roundId,
        @NotNull UUID commandId,
        @NotNull @Min(0) Long amount
    ) {}

    @GetMapping("/sessions/{id}/game/auction")
    @Operation(summary = "Состояние аукциона для ведущего", description = "Возвращает текущее состояние аукциона в сессии. Вызывается клиентом ведущего для отображения панели аукциона. Ответ отдаётся с заголовком Cache-Control: no-store, чтобы состояние не кэшировалось.")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Состояние аукциона получено"),
        @ApiResponse(responseCode = "401", description = "Пользователь не авторизован"),
        @ApiResponse(responseCode = "403", description = "Пользователь не является ведущим этой сессии"),
        @ApiResponse(responseCode = "404", description = "Сессия не найдена")
    })
    @SecurityRequirement(name = "bearerAuth")
    public ResponseEntity<AuctionState> auctionHost(
        @Parameter(description = "Идентификатор игровой сессии") @PathVariable UUID id
    ) {
        return noStore(play.auctionHost(id, currentUser.getCurrentUserId()));
    }

    @GetMapping("/lobby/{id}/game/auction")
    @Tag(name = "Ход игры (игрок)", description = "Действия игрока в лобби и игровой сессии")
    @Operation(summary = "Состояние аукциона для игрока", description = "Возвращает состояние текущего раунда аукциона для клиентского экрана игрока: лот, минимальная ставка, баланс, история ставок. Требуется заголовок X-Player-Token; при недействительном токене возвращается 401, если игра не идёт — 409. Ответ отдаётся с Cache-Control: no-store.")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Состояние аукциона получено"),
        @ApiResponse(responseCode = "401", description = "Токен игрока отсутствует или недействителен"),
        @ApiResponse(responseCode = "404", description = "Игра не найдена"),
        @ApiResponse(responseCode = "409", description = "Конфликт состояния: игра не идёт")
    })
    public ResponseEntity<AuctionState> auctionGuest(
        @Parameter(description = "Идентификатор игровой сессии") @PathVariable UUID id,
        @Parameter(description = "Токен игрока", in = ParameterIn.HEADER) @RequestHeader(value = "X-Player-Token", required = false) String token
    ) {
        return noStore(play.auctionGuest(id, token));
    }

    @PostMapping("/lobby/{id}/game/auction/bid")
    @Tag(name = "Ход игры (игрок)", description = "Действия игрока в лобби и игровой сессии")
    @Operation(summary = "Сделать ставку в аукционе", description = "Игрок делает ставку в открытом раунде аукциона. Поле commandId обеспечивает идемпотентность: повторная отправка той же ставки возвращает текущее состояние, а переиспользование идентификатора с другими параметрами отклоняется конфликтом 409. Ставка проверяется на минимум, лимит времени торгов и достаточность баллов.")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Ставка принята, возвращено состояние аукциона"),
        @ApiResponse(responseCode = "400", description = "Некорректное тело запроса"),
        @ApiResponse(responseCode = "401", description = "Токен игрока отсутствует или недействителен"),
        @ApiResponse(responseCode = "404", description = "Игра не найдена"),
        @ApiResponse(responseCode = "409", description = "Конфликт состояния: торги закрыты, ставка ниже минимума, недостаточно баллов или commandId уже использован")
    })
    public ResponseEntity<AuctionState> auctionBid(
        @Parameter(description = "Идентификатор игровой сессии") @PathVariable UUID id,
        @Parameter(description = "Токен игрока", in = ParameterIn.HEADER) @RequestHeader(value = "X-Player-Token", required = false) String token,
        @Valid @RequestBody AuctionBid request
    ) {
        return noStore(
            play.auctionBid(
                id,
                token,
                request.roundId(),
                request.commandId(),
                request.amount()
            )
        );
    }

    @PostMapping("/sessions/{id}/game/auction/close")
    @Operation(summary = "Завершить аукцион", description = "Закрывает текущий раунд аукциона и фиксирует результат ставки победителя. Вызывается ведущим после окончания времени торгов. Требуется roundId раунда, который закрывается; при несовпадении раунда возвращается конфликт 409.")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Аукцион завершён, возвращено актуальное состояние игры"),
        @ApiResponse(responseCode = "400", description = "Некорректное тело запроса"),
        @ApiResponse(responseCode = "401", description = "Пользователь не авторизован"),
        @ApiResponse(responseCode = "403", description = "Пользователь не является ведущим этой сессии"),
        @ApiResponse(responseCode = "404", description = "Сессия не найдена"),
        @ApiResponse(responseCode = "409", description = "Конфликт состояния: раунд не соответствует текущему или игра не идёт")
    })
    @SecurityRequirement(name = "bearerAuth")
    public ResponseEntity<AuctionState> auctionClose(
        @Parameter(description = "Идентификатор игровой сессии") @PathVariable UUID id,
        @Valid @RequestBody Next request
    ) {
        return noStore(
            play.auctionClose(id, currentUser.getCurrentUserId(), request.roundId())
        );
    }

    @GetMapping("/sessions/{id}/auto-advance")
    @Operation(summary = "Получить настройки автоперехода", description = "Возвращает текущие параметры автоперехода между раундами (время показа и задержка). Вызывается клиентом ведущего для отображения настроек. Ответ отдаётся с Cache-Control: no-store.")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Настройки автоперехода получены"),
        @ApiResponse(responseCode = "401", description = "Пользователь не авторизован"),
        @ApiResponse(responseCode = "403", description = "Пользователь не является ведущим этой сессии"),
        @ApiResponse(responseCode = "404", description = "Сессия не найдена")
    })
    @SecurityRequirement(name = "bearerAuth")
    public ResponseEntity<AutoAdvance> autoAdvance(
        @Parameter(description = "Идентификатор игровой сессии") @PathVariable UUID id
    ) {
        return noStore(
            play.autoAdvance(id, currentUser.getCurrentUserId(), null, false)
        );
    }

    @PutMapping("/sessions/{id}/auto-advance")
    @Operation(summary = "Обновить настройки автоперехода", description = "Изменяет параметры автоперехода между раундами: время показа результата и задержку перед следующим раундом. Вызывается ведущим из панели управления. Значения seconds и delay ограничены диапазоном от 3 до 120 секунд. Ответ отдаётся с Cache-Control: no-store.")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Настройки автоперехода обновлены"),
        @ApiResponse(responseCode = "400", description = "Некорректные параметры запроса"),
        @ApiResponse(responseCode = "401", description = "Пользователь не авторизован"),
        @ApiResponse(responseCode = "403", description = "Пользователь не является ведущим этой сессии"),
        @ApiResponse(responseCode = "404", description = "Сессия не найдена")
    })
    @SecurityRequirement(name = "bearerAuth")
    public ResponseEntity<AutoAdvance> autoAdvance(
        @Parameter(description = "Идентификатор игровой сессии") @PathVariable UUID id,
        @Valid @RequestBody AutoAdvanceRequest request
    ) {
        return noStore(
            play.autoAdvance(
                id,
                currentUser.getCurrentUserId(),
                request.seconds(),
                request.delay(),
                true
            )
        );
    }

    @GetMapping("/sessions/{id}/game/adjustments")
    @Operation(summary = "Журнал корректировок баланса", description = "Возвращает список всех ручных корректировок баланса игроков в этой сессии. Вызывается ведущим для просмотра истории начислений и списаний. Ответ отдаётся с Cache-Control: no-store.")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Список корректировок получен"),
        @ApiResponse(responseCode = "401", description = "Пользователь не авторизован"),
        @ApiResponse(responseCode = "403", description = "Пользователь не является ведущим этой сессии"),
        @ApiResponse(responseCode = "404", description = "Сессия не найдена")
    })
    @SecurityRequirement(name = "bearerAuth")
    public ResponseEntity<List<Adjustment>> adjustments(
        @Parameter(description = "Идентификатор игровой сессии") @PathVariable UUID id
    ) {
        return noStore(play.adjustments(id, currentUser.getCurrentUserId()));
    }

    @PostMapping("/sessions/{id}/game/adjustments")
    @Operation(summary = "Корректировка баланса игрока", description = "Ручная корректировка баланса указанного игрока на произвольную сумму с обязательным указанием причины. Вызывается ведущим. Поле commandId обеспечивает идемпотентность: повторный запрос с тем же commandId не применит корректировку дважды.")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Корректировка применена, возвращено состояние игры"),
        @ApiResponse(responseCode = "400", description = "Некорректное тело запроса"),
        @ApiResponse(responseCode = "401", description = "Пользователь не авторизован"),
        @ApiResponse(responseCode = "403", description = "Пользователь не является ведущим этой сессии"),
        @ApiResponse(responseCode = "404", description = "Сессия или игрок не найдены"),
        @ApiResponse(responseCode = "409", description = "Конфликт состояния: игра не идёт или команда уже применена")
    })
    @SecurityRequirement(name = "bearerAuth")
    public ResponseEntity<View> adjust(
        @Parameter(description = "Идентификатор игровой сессии") @PathVariable UUID id,
        @Valid @RequestBody AdjustmentRequest request
    ) {
        return noStore(
            play.adjust(
                id,
                currentUser.getCurrentUserId(),
                request.commandId(),
                request.playerId(),
                request.amount(),
                request.reason()
            )
        );
    }

    @PostMapping("/sessions/{id}/game/start")
    @Operation(summary = "Начать игру", description = "Переводит сессию из состояния лобби в состояние игры и запускает первый раунд. Вызывается ведущим один раз. Повторный запуск при уже идущей игре возвращает конфликт 409.")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Игра начата, возвращено состояние игры"),
        @ApiResponse(responseCode = "401", description = "Пользователь не авторизован"),
        @ApiResponse(responseCode = "403", description = "Пользователь не является ведущим этой сессии"),
        @ApiResponse(responseCode = "404", description = "Сессия не найдена"),
        @ApiResponse(responseCode = "409", description = "Игра уже начата или сессия не в состоянии лобби")
    })
    @SecurityRequirement(name = "bearerAuth")
    public ResponseEntity<View> start(
        @Parameter(description = "Идентификатор игровой сессии") @PathVariable UUID id
    ) {
        return noStore(play.start(id, currentUser.getCurrentUserId()));
    }

    @GetMapping("/sessions/{id}/game")
    @Operation(summary = "Состояние игры для ведущего", description = "Возвращает полное состояние игры с расширенными данными, доступными только ведущему. Вызывается клиентом ведущего для отображения панели управления. Ответ отдаётся с Cache-Control: no-store.")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Состояние игры получено"),
        @ApiResponse(responseCode = "401", description = "Пользователь не авторизован"),
        @ApiResponse(responseCode = "403", description = "Пользователь не является ведущим этой сессии"),
        @ApiResponse(responseCode = "404", description = "Сессия не найдена")
    })
    @SecurityRequirement(name = "bearerAuth")
    public ResponseEntity<View> host(
        @Parameter(description = "Идентификатор игровой сессии") @PathVariable UUID id
    ) {
        return noStore(play.hostView(id, currentUser.getCurrentUserId()));
    }

    @PostMapping("/sessions/{id}/game/next")
    @Operation(summary = "Перейти к следующему шагу", description = "Переключает игру к следующему шагу или раунду в текущей фазе. Вызывается ведущим. Требуется roundId текущего раунда; при несоответствии возвращается конфликт 409. Ответ отдаётся с Cache-Control: no-store.")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Шаг выполнен, возвращено состояние игры"),
        @ApiResponse(responseCode = "400", description = "Некорректное тело запроса"),
        @ApiResponse(responseCode = "401", description = "Пользователь не авторизован"),
        @ApiResponse(responseCode = "403", description = "Пользователь не является ведущим этой сессии"),
        @ApiResponse(responseCode = "404", description = "Сессия не найдена"),
        @ApiResponse(responseCode = "409", description = "Конфликт состояния: раунд не соответствует текущему или игра не идёт")
    })
    @SecurityRequirement(name = "bearerAuth")
    public ResponseEntity<View> next(
        @Parameter(description = "Идентификатор игровой сессии") @PathVariable UUID id,
        @Valid @RequestBody Next request
    ) {
        return noStore(
            play.next(id, currentUser.getCurrentUserId(), request.roundId())
        );
    }

    @PostMapping("/sessions/{id}/game/close-round")
    @Operation(summary = "Закрыть текущий раунд", description = "Досрочно закрывает указанный раунд и переходит к подведению итогов. Вызывается ведущим. Требуется roundId закрываемого раунда; при несоответствии возвращается конфликт 409.")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Раунд закрыт, возвращено состояние игры"),
        @ApiResponse(responseCode = "400", description = "Некорректное тело запроса"),
        @ApiResponse(responseCode = "401", description = "Пользователь не авторизован"),
        @ApiResponse(responseCode = "403", description = "Пользователь не является ведущим этой сессии"),
        @ApiResponse(responseCode = "404", description = "Сессия не найдена"),
        @ApiResponse(responseCode = "409", description = "Конфликт состояния: раунд не соответствует текущему или игра не идёт")
    })
    @SecurityRequirement(name = "bearerAuth")
    public ResponseEntity<View> closeRound(
        @Parameter(description = "Идентификатор игровой сессии") @PathVariable UUID id,
        @Valid @RequestBody Next request
    ) {
        return noStore(
            play.closeRound(id, currentUser.getCurrentUserId(), request.roundId())
        );
    }

    @PostMapping("/sessions/{id}/game/resolve")
    @Operation(summary = "Разрешить спорный исход раунда", description = "Позволяет ведущему вручную выбрать исход (опцию) для разрешения неопределённого или спорного результата раунда. Вызывается ведущим. Требуется roundId и номер опции; при некорректной опции возвращается ошибка валидации 400.")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Исход разрешён, возвращено состояние игры"),
        @ApiResponse(responseCode = "400", description = "Некорректное тело запроса или недопустимая опция"),
        @ApiResponse(responseCode = "401", description = "Пользователь не авторизован"),
        @ApiResponse(responseCode = "403", description = "Пользователь не является ведущим этой сессии"),
        @ApiResponse(responseCode = "404", description = "Сессия не найдена"),
        @ApiResponse(responseCode = "409", description = "Конфликт состояния: раунд не соответствует текущему или игра не идёт")
    })
    @SecurityRequirement(name = "bearerAuth")
    public ResponseEntity<View> resolve(
        @Parameter(description = "Идентификатор игровой сессии") @PathVariable UUID id,
        @Valid @RequestBody Choice request
    ) {
        return noStore(
            play.resolve(id, currentUser.getCurrentUserId(), request.roundId(), request.option())
        );
    }

    @PostMapping("/sessions/{id}/game/reveal-preset")
    @Operation(summary = "Показать заранее подготовленный исход рынка", description = "Открывает заранее заготовленный (preset) результат рынка в текущем раунде. Вызывается ведущим. Требуется roundId; при несоответствии возвращается конфликт 409.")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Исход раскрыт, возвращено состояние игры"),
        @ApiResponse(responseCode = "400", description = "Некорректное тело запроса"),
        @ApiResponse(responseCode = "401", description = "Пользователь не авторизован"),
        @ApiResponse(responseCode = "403", description = "Пользователь не является ведущим этой сессии"),
        @ApiResponse(responseCode = "404", description = "Сессия не найдена"),
        @ApiResponse(responseCode = "409", description = "Конфликт состояния: раунд не соответствует текущему или игра не идёт")
    })
    @SecurityRequirement(name = "bearerAuth")
    public ResponseEntity<View> revealPreset(
        @Parameter(description = "Идентификатор игровой сессии") @PathVariable UUID id,
        @Valid @RequestBody Next request
    ) {
        return noStore(
            play.revealPresetMarket(id, currentUser.getCurrentUserId(), request.roundId())
        );
    }

    @PostMapping("/sessions/{id}/game/market/video/start")
    @Operation(summary = "Запустить видео рынка", description = "Запускает показ видео в рамках рыночного раунда. Вызывается ведущим. Требуется roundId текущего раунда; при несоответствии возвращается конфликт 409.")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Видео запущено, возвращено состояние игры"),
        @ApiResponse(responseCode = "400", description = "Некорректное тело запроса"),
        @ApiResponse(responseCode = "401", description = "Пользователь не авторизован"),
        @ApiResponse(responseCode = "403", description = "Пользователь не является ведущим этой сессии"),
        @ApiResponse(responseCode = "404", description = "Сессия не найдена"),
        @ApiResponse(responseCode = "409", description = "Конфликт состояния: раунд не соответствует текущему или игра не идёт")
    })
    @SecurityRequirement(name = "bearerAuth")
    public ResponseEntity<View> startMarketVideo(
        @Parameter(description = "Идентификатор игровой сессии") @PathVariable UUID id,
        @Valid @RequestBody Next request
    ) {
        return noStore(
            play.startMarketVideo(id, currentUser.getCurrentUserId(), request.roundId())
        );
    }

    @PostMapping("/sessions/{id}/game/market/video/finished")
    @Operation(summary = "Завершить видео рынка штатно", description = "Отмечает штатное завершение показа видео рыночного раунда и возвращает управление ходу игры. Вызывается ведущим. Требуется roundId; при несоответствии возвращается конфликт 409.")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Видео завершено, возвращено состояние игры"),
        @ApiResponse(responseCode = "400", description = "Некорректное тело запроса"),
        @ApiResponse(responseCode = "401", description = "Пользователь не авторизован"),
        @ApiResponse(responseCode = "403", description = "Пользователь не является ведущим этой сессии"),
        @ApiResponse(responseCode = "404", description = "Сессия не найдена"),
        @ApiResponse(responseCode = "409", description = "Конфликт состояния: раунд не соответствует текущему или игра не идёт")
    })
    @SecurityRequirement(name = "bearerAuth")
    public ResponseEntity<View> finishMarketVideo(
        @Parameter(description = "Идентификатор игровой сессии") @PathVariable UUID id,
        @Valid @RequestBody Next request
    ) {
        return noStore(
            play.finishMarketVideo(id, currentUser.getCurrentUserId(), request.roundId(), false)
        );
    }

    @PostMapping("/sessions/{id}/game/market/video/skip")
    @Operation(summary = "Пропустить видео рынка", description = "Досрочно пропускает показ видео рыночного раунда. Вызывается ведущим. Требуется roundId; при несоответствии возвращается конфликт 409.")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Видео пропущено, возвращено состояние игры"),
        @ApiResponse(responseCode = "400", description = "Некорректное тело запроса"),
        @ApiResponse(responseCode = "401", description = "Пользователь не авторизован"),
        @ApiResponse(responseCode = "403", description = "Пользователь не является ведущим этой сессии"),
        @ApiResponse(responseCode = "404", description = "Сессия не найдена"),
        @ApiResponse(responseCode = "409", description = "Конфликт состояния: раунд не соответствует текущему или игра не идёт")
    })
    @SecurityRequirement(name = "bearerAuth")
    public ResponseEntity<View> skipMarketVideo(
        @Parameter(description = "Идентификатор игровой сессии") @PathVariable UUID id,
        @Valid @RequestBody Next request
    ) {
        return noStore(
            play.finishMarketVideo(id, currentUser.getCurrentUserId(), request.roundId(), true)
        );
    }

    @GetMapping("/sessions/{id}/display/jeopardy")
    @Operation(summary = "Состояние «Своей игры» для общего экрана", description = "Возвращает состояние раунда «Своя игра» для отображения на общем экране (дисплей ведущего). Вызывается клиентом экрана. Ответ отдаётся с Cache-Control: no-store, чтобы состояние не кэшировалось.")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Состояние «Своей игры» получено"),
        @ApiResponse(responseCode = "401", description = "Пользователь не авторизован"),
        @ApiResponse(responseCode = "403", description = "Пользователь не является ведущим этой сессии"),
        @ApiResponse(responseCode = "404", description = "Сессия не найдена")
    })
    @SecurityRequirement(name = "bearerAuth")
    public ResponseEntity<JeopardyState> jeopardyDisplay(
        @Parameter(description = "Идентификатор игровой сессии") @PathVariable UUID id
    ) {
        return noStore(
            play.jeopardyDisplay(id, currentUser.getCurrentUserId())
        );
    }

    @GetMapping("/sessions/{id}/game/jeopardy")
    @Operation(summary = "Состояние «Своей игры» для ведущего", description = "Возвращает полное состояние раунда «Своя игра» с данными, доступными только ведущему. Вызывается клиентом ведущего для отображения панели управления. Ответ отдаётся с Cache-Control: no-store.")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Состояние «Своей игры» получено"),
        @ApiResponse(responseCode = "401", description = "Пользователь не авторизован"),
        @ApiResponse(responseCode = "403", description = "Пользователь не является ведущим этой сессии"),
        @ApiResponse(responseCode = "404", description = "Сессия не найдена")
    })
    @SecurityRequirement(name = "bearerAuth")
    public ResponseEntity<JeopardyState> jeopardyHost(
        @Parameter(description = "Идентификатор игровой сессии") @PathVariable UUID id
    ) {
        return noStore(
            play.jeopardyHost(id, currentUser.getCurrentUserId())
        );
    }

    @GetMapping("/lobby/{id}/game/jeopardy")
    @Tag(name = "Ход игры (игрок)", description = "Действия игрока в лобби и игровой сессии")
    @Operation(summary = "Состояние «Своей игры» для игрока", description = "Возвращает состояние раунда «Своя игра» для клиентского экрана игрока: доска вопросов, счёт, очередь ответа. Требуется заголовок X-Player-Token; при закрытой или истёкшей игре возвращается 409. Ответ отдаётся с Cache-Control: no-store.")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Состояние «Своей игры» получено"),
        @ApiResponse(responseCode = "401", description = "Токен игрока отсутствует или недействителен"),
        @ApiResponse(responseCode = "404", description = "Игра не найдена"),
        @ApiResponse(responseCode = "409", description = "Конфликт состояния: игра закрыта или не идёт")
    })
    public ResponseEntity<JeopardyState> jeopardyGuest(
        @Parameter(description = "Идентификатор игровой сессии") @PathVariable UUID id,
        @Parameter(description = "Токен игрока", in = ParameterIn.HEADER) @RequestHeader(value = "X-Player-Token", required = false) String token
    ) {
        return noStore(play.jeopardyGuest(id, token));
    }

    @PostMapping("/sessions/{id}/game/jeopardy/select")
    @Operation(summary = "Выбрать вопрос в «Своей игре»", description = "Ведущий открывает выбранный вопрос раунда «Своя игра». Требуется roundId и questionId выбранного вопроса; при несоответствии возвращается конфликт 409.")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Вопрос открыт, возвращено состояние игры"),
        @ApiResponse(responseCode = "400", description = "Некорректное тело запроса"),
        @ApiResponse(responseCode = "401", description = "Пользователь не авторизован"),
        @ApiResponse(responseCode = "403", description = "Пользователь не является ведущим этой сессии"),
        @ApiResponse(responseCode = "404", description = "Сессия не найдена"),
        @ApiResponse(responseCode = "409", description = "Конфликт состояния: раунд или вопрос не соответствуют текущему")
    })
    @SecurityRequirement(name = "bearerAuth")
    public ResponseEntity<View> jeopardySelect(
        @Parameter(description = "Идентификатор игровой сессии") @PathVariable UUID id,
        @Valid @RequestBody JeopardySelection request
    ) {
        return noStore(
            play.selectJeopardy(id, currentUser.getCurrentUserId(), request.roundId(), request.questionId())
        );
    }

    @PostMapping("/lobby/{id}/game/jeopardy/select")
    @Tag(name = "Ход игры (игрок)", description = "Действия игрока в лобби и игровой сессии")
    @Operation(summary = "Выбрать или проголосовать за вопрос в «Своей игре»", description = "Игрок выбирает вопрос на доске «Своей игры». В режиме голосование (VOTE) сохраняется голос игрока, повторная отправка того же голоса идемпотентна; в режиме по кругу (ROUND_ROBIN) право выбора принадлежит следующему игроку по очереди. Требуется roundId текущего раунда; при несоответствии возвращается конфликт 409.")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Голос принят, возвращено состояние игры"),
        @ApiResponse(responseCode = "400", description = "Некорректное тело запроса"),
        @ApiResponse(responseCode = "401", description = "Токен игрока отсутствует или недействителен"),
        @ApiResponse(responseCode = "404", description = "Игра не найдена"),
        @ApiResponse(responseCode = "409", description = "Конфликт состояния: раунд изменился, вопрос недоступен или выбор принадлежит другому игроку")
    })
    public ResponseEntity<View> jeopardyPlayerSelect(
        @Parameter(description = "Идентификатор игровой сессии") @PathVariable UUID id,
        @Parameter(description = "Токен игрока", in = ParameterIn.HEADER) @RequestHeader(value = "X-Player-Token", required = false) String token,
        @Valid @RequestBody JeopardySelection request
    ) {
        return noStore(
            play.selectJeopardyPlayer(id, token, request.roundId(), request.questionId())
        );
    }

    @PostMapping("/sessions/{id}/game/jeopardy/close-vote")
    @Operation(summary = "Закрыть голосование в «Своей игре»", description = "Останавливает приём ответов игроков и закрывает голосование по открытому вопросу. Вызывается ведущим. Требуется roundId; при несоответствии возвращается конфликт 409.")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Голосование закрыто, возвращено состояние игры"),
        @ApiResponse(responseCode = "400", description = "Некорректное тело запроса"),
        @ApiResponse(responseCode = "401", description = "Пользователь не авторизован"),
        @ApiResponse(responseCode = "403", description = "Пользователь не является ведущим этой сессии"),
        @ApiResponse(responseCode = "404", description = "Сессия не найдена"),
        @ApiResponse(responseCode = "409", description = "Конфликт состояния: раунд не соответствует текущему или игра не идёт")
    })
    @SecurityRequirement(name = "bearerAuth")
    public ResponseEntity<View> jeopardyCloseVote(
        @Parameter(description = "Идентификатор игровой сессии") @PathVariable UUID id,
        @Valid @RequestBody Next request
    ) {
        return noStore(
            play.closeJeopardyVote(id, currentUser.getCurrentUserId(), request.roundId())
        );
    }

    @PostMapping("/sessions/{id}/game/jeopardy/judge")
    @Operation(summary = "Оценить ответ игрока в «Своей игре»", description = "Ведущий засчитывает или не засчитывает ответ игрока, указанного в поле respondentId. Требуется roundId открытого раунда; при несоответствии возвращается конфликт 409.")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Оценка принята, возвращено состояние игры"),
        @ApiResponse(responseCode = "400", description = "Некорректное тело запроса"),
        @ApiResponse(responseCode = "401", description = "Пользователь не авторизован"),
        @ApiResponse(responseCode = "403", description = "Пользователь не является ведущим этой сессии"),
        @ApiResponse(responseCode = "404", description = "Сессия или игрок не найдены"),
        @ApiResponse(responseCode = "409", description = "Конфликт состояния: раунд не соответствует текущему или игра не идёт")
    })
    @SecurityRequirement(name = "bearerAuth")
    public ResponseEntity<View> jeopardyJudge(
        @Parameter(description = "Идентификатор игровой сессии") @PathVariable UUID id,
        @Valid @RequestBody JeopardyJudgement request
    ) {
        return noStore(
            play.judgeJeopardy(
                id,
                currentUser.getCurrentUserId(),
                request.roundId(),
                request.correct(),
                request.respondentId(),
                true
            )
        );
    }

    @PostMapping("/lobby/{id}/game/jeopardy/ready")
    @Tag(name = "Ход игры (игрок)", description = "Действия игрока в лобби и игровой сессии")
    @Operation(summary = "Нажать «Готов» в «Своей игре»", description = "Игрок фиксирует готовность отвечать на открытый вопрос; сервер возвращает порядковый номер нажатия (квитанцию). Повторное нажатие идемпотентно и возвращает уже сохранённую квитанцию. Требуется roundId открытого раунда; если приём закрыт, возвращается конфликт 409.")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Готовность зарегистрирована, возвращена квитанция с позицией"),
        @ApiResponse(responseCode = "400", description = "Некорректное тело запроса"),
        @ApiResponse(responseCode = "401", description = "Токен игрока отсутствует или недействителен"),
        @ApiResponse(responseCode = "404", description = "Игра не найдена"),
        @ApiResponse(responseCode = "409", description = "Конфликт состояния: приём готовности закрыт или игра не идёт")
    })
    public ResponseEntity<JeopardyBuzzer.Receipt> jeopardyReady(
        @Parameter(description = "Идентификатор игровой сессии") @PathVariable UUID id,
        @Parameter(description = "Токен игрока", in = ParameterIn.HEADER) @RequestHeader(value = "X-Player-Token", required = false) String token,
        @Valid @RequestBody Next request
    ) {
        return noStore(
            play.readyJeopardy(id, token, request.roundId())
        );
    }

    @PostMapping("/lobby/{id}/game/jeopardy/answer")
    @Tag(name = "Ход игры (игрок)", description = "Действия игрока в лобби и игровой сессии")
    @Operation(summary = "Ответить на вопрос в «Своей игре»", description = "Игрок с правом ответа выбирает вариант(ы) открытого вопроса; сервер сразу вычисляет правильность и начисляет или списывает баллы. Повторная отправка того же ответа идемпотентна, при изменении выбора возвращается конфликт 409. Ответ доступен только игроку, нажавшему «Готов» первым.")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Ответ принят, возвращено состояние игры"),
        @ApiResponse(responseCode = "400", description = "Некорректное тело запроса"),
        @ApiResponse(responseCode = "401", description = "Токен игрока отсутствует или недействителен"),
        @ApiResponse(responseCode = "404", description = "Игра не найдена"),
        @ApiResponse(responseCode = "409", description = "Конфликт состояния: раунд изменился, ответ уже принят или право ответа принадлежит другому игроку")
    })
    public ResponseEntity<View> jeopardyAnswer(
        @Parameter(description = "Идентификатор игровой сессии") @PathVariable UUID id,
        @Parameter(description = "Токен игрока", in = ParameterIn.HEADER) @RequestHeader(value = "X-Player-Token", required = false) String token,
        @Valid @RequestBody AnswerChoice request
    ) {
        return noStore(
            play.answerJeopardy(id, token, request.roundId(), request.selected())
        );
    }

    @GetMapping("/sessions/{id}/game/case")
    @Operation(summary = "Состояние раунда «Кейс» для ведущего", description = "Возвращает состояние раунда с кейсами и результаты прокруток для клиента ведущего. Ответ отдаётся с Cache-Control: no-store, чтобы состояние не кэшировалось.")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Состояние раунда «Кейс» получено"),
        @ApiResponse(responseCode = "401", description = "Пользователь не авторизован"),
        @ApiResponse(responseCode = "403", description = "Пользователь не является ведущим этой сессии"),
        @ApiResponse(responseCode = "404", description = "Сессия не найдена")
    })
    @SecurityRequirement(name = "bearerAuth")
    public ResponseEntity<CaseState> caseHost(
        @Parameter(description = "Идентификатор игровой сессии") @PathVariable UUID id
    ) {
        return noStore(play.caseHost(id, currentUser.getCurrentUserId()));
    }

    @GetMapping("/lobby/{id}/game/case")
    @Tag(name = "Ход игры (игрок)", description = "Действия игрока в лобби и игровой сессии")
    @Operation(summary = "Состояние раунда «Кейс» для игрока", description = "Возвращает состояние раунда с кейсами и результаты прокруток для клиентского экрана игрока, включая его выигрыши. Требуется заголовок X-Player-Token; если игра не идёт, возвращается 409. Ответ отдаётся с Cache-Control: no-store.")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Состояние раунда «Кейс» получено"),
        @ApiResponse(responseCode = "401", description = "Токен игрока отсутствует или недействителен"),
        @ApiResponse(responseCode = "404", description = "Игра не найдена"),
        @ApiResponse(responseCode = "409", description = "Конфликт состояния: игра не идёт")
    })
    public ResponseEntity<CaseState> caseGuest(
        @Parameter(description = "Идентификатор игровой сессии") @PathVariable UUID id,
        @Parameter(description = "Токен игрока", in = ParameterIn.HEADER) @RequestHeader(value = "X-Player-Token", required = false) String token
    ) {
        return noStore(play.caseGuest(id, token));
    }

    @PostMapping("/sessions/{id}/game/case/spin")
    @Operation(summary = "Крутить колесо в раунде «Кейс»", description = "Запускает прокрутку колеса с кейсами. Результат определяется сервером; клиентская анимация только отображает уже известный результат. Вызывается ведущим, требуется roundId; при несоответствии возвращается конфликт 409.")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Прокрутка кейса запущена, возвращено состояние раунда"),
        @ApiResponse(responseCode = "400", description = "Некорректное тело запроса"),
        @ApiResponse(responseCode = "401", description = "Пользователь не авторизован"),
        @ApiResponse(responseCode = "403", description = "Пользователь не является ведущим этой сессии"),
        @ApiResponse(responseCode = "404", description = "Сессия не найдена"),
        @ApiResponse(responseCode = "409", description = "Конфликт состояния: раунд не соответствует текущему или игра не идёт")
    })
    @SecurityRequirement(name = "bearerAuth")
    public ResponseEntity<CaseState> caseSpin(
        @Parameter(description = "Идентификатор игровой сессии") @PathVariable UUID id,
        @Valid @RequestBody Next request
    ) {
        return noStore(
            play.spinCase(id, currentUser.getCurrentUserId(), request.roundId())
        );
    }

    @GetMapping("/sessions/{id}/game/roulette")
    @Operation(summary = "Состояние рулетки для ведущего", description = "Возвращает состояние раунда с рулеткой и принятые ставки для клиента ведущего. Ответ отдаётся с Cache-Control: no-store, чтобы состояние не кэшировалось.")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Состояние рулетки получено"),
        @ApiResponse(responseCode = "401", description = "Пользователь не авторизован"),
        @ApiResponse(responseCode = "403", description = "Пользователь не является ведущим этой сессии"),
        @ApiResponse(responseCode = "404", description = "Сессия не найдена")
    })
    @SecurityRequirement(name = "bearerAuth")
    public ResponseEntity<RouletteState> rouletteHost(
        @Parameter(description = "Идентификатор игровой сессии") @PathVariable UUID id
    ) {
        return noStore(play.rouletteHost(id, currentUser.getCurrentUserId()));
    }

    @GetMapping("/lobby/{id}/game/roulette")
    @Tag(name = "Ход игры (игрок)", description = "Действия игрока в лобби и игровой сессии")
    @Operation(summary = "Состояние рулетки для игрока", description = "Возвращает состояние раунда с рулеткой, лимиты ставок и принятые ставки игрока для клиентского экрана. Требуется заголовок X-Player-Token; если игра не идёт, возвращается 409. Ответ отдаётся с Cache-Control: no-store.")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Состояние рулетки получено"),
        @ApiResponse(responseCode = "401", description = "Токен игрока отсутствует или недействителен"),
        @ApiResponse(responseCode = "404", description = "Игра не найдена"),
        @ApiResponse(responseCode = "409", description = "Конфликт состояния: игра не идёт")
    })
    public ResponseEntity<RouletteState> rouletteGuest(
        @Parameter(description = "Идентификатор игровой сессии") @PathVariable UUID id,
        @Parameter(description = "Токен игрока", in = ParameterIn.HEADER) @RequestHeader(value = "X-Player-Token", required = false) String token
    ) {
        return noStore(play.rouletteGuest(id, token));
    }

    @PostMapping("/lobby/{id}/game/roulette/bet")
    @Tag(name = "Ход игры (игрок)", description = "Действия игрока в лобби и игровой сессии")
    @Operation(summary = "Сделать ставку в рулетке", description = "Игрок делает ставку на открытый сектор рулетки (номер, цвет, чётность) в приёме ставок раунда. Поле commandId обеспечивает идемпотентность: повторная отправка той же ставки возвращает текущее состояние, переиспользование идентификатора с другими параметрами отклоняется конфликтом 409. Проверяются минимум, баланс игрока и предел ставок на раунд.")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Ставка принята, возвращено состояние рулетки"),
        @ApiResponse(responseCode = "400", description = "Некорректное тело запроса"),
        @ApiResponse(responseCode = "401", description = "Токен игрока отсутствует или недействителен"),
        @ApiResponse(responseCode = "404", description = "Игра не найдена"),
        @ApiResponse(responseCode = "409", description = "Конфликт состояния: приём ставок закрыт, ставка ниже минимума, недостаточно баллов или commandId уже использован")
    })
    public ResponseEntity<RouletteState> rouletteBet(
        @Parameter(description = "Идентификатор игровой сессии") @PathVariable UUID id,
        @Parameter(description = "Токен игрока", in = ParameterIn.HEADER) @RequestHeader(value = "X-Player-Token", required = false) String token,
        @Valid @RequestBody RouletteBetRequest request
    ) {
        return noStore(
            play.rouletteBet(
                id,
                token,
                request.roundId(),
                request.commandId(),
                request.kind(),
                request.number(),
                request.amount()
            )
        );
    }

    @GetMapping("/lobby/{id}/game")
    @Tag(name = "Ход игры (игрок)", description = "Действия игрока в лобби и игровой сессии")
    @Operation(summary = "Общее состояние игры для игрока", description = "Возвращает единый снимок игрового состояния для клиентского экрана игрока: текущий режим, раунд, счёт, очередь хода. Вызывается игроком после входа в лобби; требуется заголовок X-Player-Token. Если игра закрыта или истекла, возвращается 410. Ответ отдаётся с Cache-Control: no-store.")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Состояние игры получено"),
        @ApiResponse(responseCode = "401", description = "Токен игрока отсутствует или недействителен"),
        @ApiResponse(responseCode = "404", description = "Игра не найдена"),
        @ApiResponse(responseCode = "409", description = "Конфликт состояния: игра не идёт"),
        @ApiResponse(responseCode = "410", description = "Игра закрыта или истекла")
    })
    public ResponseEntity<View> guest(
        @Parameter(description = "Идентификатор игровой сессии") @PathVariable UUID id,
        @Parameter(description = "Токен игрока", in = ParameterIn.HEADER) @RequestHeader(value = "X-Player-Token", required = false) String token
    ) {
        return noStore(play.guestView(id, token));
    }

    @PostMapping("/lobby/{id}/game/answer")
    @Tag(name = "Ход игры (игрок)", description = "Действия игрока в лобби и игровой сессии")
    @Operation(summary = "Ответить на вопрос викторины", description = "Игрок выбирает один или несколько вариантов открытого вопроса викторины; сервер сразу вычисляет правильность и обновляет счёт. Требуется roundId текущего раунда; если вопрос уже завершён, возвращается конфликт 409. Повторная отправка того же ответа идемпотентна.")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Ответ принят, возвращено состояние игры"),
        @ApiResponse(responseCode = "400", description = "Некорректное тело запроса"),
        @ApiResponse(responseCode = "401", description = "Токен игрока отсутствует или недействителен"),
        @ApiResponse(responseCode = "404", description = "Игра не найдена"),
        @ApiResponse(responseCode = "409", description = "Конфликт состояния: раунд изменился, вопрос завершён или ответ уже принят")
    })
    public ResponseEntity<View> answer(
        @Parameter(description = "Идентификатор игровой сессии") @PathVariable UUID id,
        @Parameter(description = "Токен игрока", in = ParameterIn.HEADER) @RequestHeader(value = "X-Player-Token", required = false) String token,
        @Valid @RequestBody AnswerChoice request
    ) {
        return noStore(
            play.answer(id, token, request.roundId(), request.selected())
        );
    }

    @PostMapping("/lobby/{id}/game/bet")
    @Tag(name = "Ход игры (игрок)", description = "Действия игрока в лобби и игровой сессии")
    @Operation(summary = "Сделать ставку в режиме рынка", description = "Игрок делает ставку на исход открытого раунда режима «Рынок», указывая сумму. Поле expectedRevision защищает от устаревшего состояния: при несовпадении возвращается конфликт 409 с просьбой проверить сумму. Некорректная ставка также отклоняется конфликтом 409.")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Ставка принята, возвращено состояние игры"),
        @ApiResponse(responseCode = "400", description = "Некорректное тело запроса"),
        @ApiResponse(responseCode = "401", description = "Токен игрока отсутствует или недействителен"),
        @ApiResponse(responseCode = "404", description = "Игра не найдена"),
        @ApiResponse(responseCode = "409", description = "Конфликт состояния: устаревшая ревизия, некорректная ставка или раунд изменился")
    })
    public ResponseEntity<View> bet(
        @Parameter(description = "Идентификатор игровой сессии") @PathVariable UUID id,
        @Parameter(description = "Токен игрока", in = ParameterIn.HEADER) @RequestHeader(value = "X-Player-Token", required = false) String token,
        @Valid @RequestBody Bet request
    ) {
        return noStore(
            play.bet(
                id,
                token,
                request.roundId(),
                request.outcome(),
                request.amount(),
                request.expectedRevision()
            )
        );
    }

    @ExceptionHandler(LobbyException.class)
    public ResponseEntity<ErrorResponse> error(LobbyException e) {
        return ResponseEntity.status(e.status())
            .cacheControl(CacheControl.noStore())
            .body(new ErrorResponse(e.getMessage()));
    }

    private static <T> ResponseEntity<T> noStore(T body) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(body);
    }
}
