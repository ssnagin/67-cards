package com.cards.modules.games.model;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;
import java.util.UUID;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * Контейнер DTO-моделей лобби: игроки, сессии ведущего и гостя, запросы на вход по коду
 * и результат входа. Модели описывают жизненный цикл игровой комнаты от приглашения
 * до старта раунда и используются API лобби и игровым движком.
 */
public final class LobbyModels {
    /** Закрытый конструктор служебного класса контейнера DTO лобби. */
    private LobbyModels() {}

    /**
     * Статус сессии лобби. LOBBY — комната активна и принимает игроков; EXPIRED — приглашение
     * истекло (вычисляется по моменту истечения, вход возвращает HTTP 410 GONE); CLOSED —
     * комната закрыта; KICKED — гостевую сессию удалили из комнаты; RUNNING — раунд идёт;
     * FINISHED — игра завершена.
     */
    @Schema(description = "Статус игровой сессии: LOBBY — приём игроков, RUNNING — игра идёт, FINISHED — игра завершена, CLOSED — комната закрыта, EXPIRED — приглашение истекло, KICKED — игрок исключён.")
    public enum Status {
        /** Комната активна и принимает игроков. */
        @Schema(description = "Комната активна и принимает игроков")
        LOBBY,
        /** Приглашение истекло; вход возвращает 410. */
        @Schema(description = "Приглашение истекло; вход возвращает 410")
        EXPIRED,
        /** Комната закрыта ведущим. */
        @Schema(description = "Комната закрыта ведущим")
        CLOSED,
        /** Гостевую сессию удалили из комнаты. */
        @Schema(description = "Гостевую сессию удалили из комнаты")
        KICKED,
        /** Раунд игры идёт. */
        @Schema(description = "Раунд игры идёт")
        RUNNING,
        /** Игра завершена. */
        @Schema(description = "Игра завершена")
        FINISHED
    }

    private static final String AVATAR_PATTERN = "avatar-(0[1-9]|1[0-9]|20)";

    /**
     * Игрок в лобби: идентификатор, отображаемое имя и аватар (одна из 20 predefined-картинок).
     * Имя валидируется на клиенте; аватар выбирается из фиксированного набора.
     *
     * @param id идентификатор игрока
     * @param name имя игрока (до 80 символов)
     * @param avatar идентификатор аватар вида avatar-01…avatar-20 или null
     */
    @Schema(description = "Игрок в лобби: идентификатор, отображаемое имя и аватар (одна из 20 predefined-картинок). Имя валидируется на клиенте; аватар выбирается из фиксированного набора.")
    public record Player(@Schema(description = "идентификатор игрока", example = "550e8400-e29b-41d4-a716-446655440000") UUID id, @Schema(description = "имя игрока (до 80 символов)", example = "Мария") String name, @Schema(description = "идентификатор аватар вида avatar-01…avatar-20 или null", example = "avatar-05") String avatar) {
        /**
         * Совместимый конструктор игрока без аватара.
         *
         * @param id идентификатор игрока
         * @param name имя игрока
         */
        public Player(UUID id, String name) { this(id, name, null); }
    }

    /**
     * Сессия ведущего: комната, которую он создаёт, с кодом входа, приглашением,
     * списком игроков и текущим статусом. Код используется гостями для входа в комнату.
     *
     * @param id идентификатор сессии ведущего
     * @param code шестизначный код входа в комнату
     * @param inviteId идентификатор приглашения или null
     * @param players список игроков в комнате
     * @param status текущий статус сессии
     */
    @Schema(description = "Сессия ведущего: комната, которую он создаёт, с кодом входа, приглашением, списком игроков и текущим статусом. Код используется гостями для входа в комнату.")
    public record HostSession(@Schema(description = "идентификатор сессии ведущего", example = "550e8400-e29b-41d4-a716-446655440000") UUID id, @Schema(description = "шестизначный код входа в комнату", example = "482913") String code, @Schema(description = "идентификатор приглашения или null", example = "550e8400-e29b-41d4-a716-446655440000") UUID inviteId, @Schema(description = "список игроков в комнате") List<Player> players, @Schema(description = "текущий статус сессии", example = "RUNNING") Status status) {}

    /**
     * Краткое представление активной комнаты для списка доступных сессий:
     * заголовок, код входа и количество игроков без состава и статуса.
     *
     * @param id идентификатор сессии
     * @param title заголовок события
     * @param code шестизначный код входа
     * @param playerCount количество игроков в комнате
     */
    @Schema(description = "Краткое представление активной комнаты для списка доступных сессий: заголовок, код входа и количество игроков без состава и статуса.")
    public record ActiveSession(@Schema(description = "идентификатор сессии", example = "550e8400-e29b-41d4-a716-446655440000") UUID id, @Schema(description = "заголовок события", example = "История России") String title, @Schema(description = "шестизначный код входа", example = "482913") String code, @Schema(description = "количество игроков в комнате", example = "8") int playerCount) {}

    /**
     * Гостевая сессия: то, что видит игрок после входа по коду или приглашению —
     * список игроков комнаты и её статус. Используется гостями до старта раунда.
     *
     * @param id идентификатор сессии
     * @param players список игроков в комнате
     * @param status текущий статус сессии
     */
    @Schema(description = "Гостевая сессия: то, что видит игрок после входа по коду или приглашению — список игроков комнаты и её статус. Используется гостями до старта раунда.")
    public record GuestSession(@Schema(description = "идентификатор сессии", example = "550e8400-e29b-41d4-a716-446655440000") UUID id, @Schema(description = "список игроков в комнате") List<Player> players, @Schema(description = "текущий статус сессии", example = "RUNNING") Status status) {}

    /**
     * Запрос входа гостя в комнату: шестизначный код, имя игрока и опционально
     * приглашение с аватаром. Код и имя обязательны, inviteId и avatar — нет.
     *
     * @param code шестизначный код комнаты
     * @param name имя игрока (до 80 символов)
     * @param inviteId идентификатор приглашения (UUID) или null
     * @param avatar идентификатор аватар вида avatar-01…avatar-20 или null
     */
    @Schema(description = "Запрос входа гостя в комнату: шестизначный код, имя игрока и опционально приглашение с аватаром. Код и имя обязательны, inviteId и avatar — нет.")
    public record JoinRequest(
        @Schema(description = "шестизначный код комнаты", example = "482913") @NotBlank @Pattern(regexp = "[0-9]{6}") String code,
        @Schema(description = "имя игрока (до 80 символов)", example = "Мария") @NotBlank @Size(max = 80) String name,
        @Schema(description = "идентификатор приглашения (UUID) или null", example = "550e8400-e29b-41d4-a716-446655440000") @Pattern(regexp = "(?i)[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}") String inviteId,
        @Schema(description = "идентификатор аватар вида avatar-01…avatar-20 или null", example = "avatar-05") @Pattern(regexp = AVATAR_PATTERN) String avatar
    ) {
        /**
         * Совместимый конструктор запроса входа без аватара.
         *
         * @param code шестизначный код комнаты
         * @param name имя игрока
         * @param inviteId идентификатор приглашения или null
         */
        public JoinRequest(String code, String name, String inviteId) { this(code, name, inviteId, null); }
    }

    /**
     * Запрос входа авторизованного пользователя в комнату по коду и приглашению.
     * В отличие от {@link JoinRequest} не содержит имени — оно берётся из учётной записи;
     * опционально задаёт аватар.
     *
     * @param code шестизначный код комнаты
     * @param inviteId идентификатор приглашения (UUID) или null
     * @param avatar идентификатор аватар вида avatar-01…avatar-20 или null
     */
    @Schema(description = "Запрос входа авторизованного пользователя в комнату по коду и приглашению. В отличие от JoinRequest не содержит имени — оно берётся из учётной записи; опционально задаёт аватар.")
    public record AccountJoinRequest(
        @Schema(description = "шестизначный код комнаты", example = "482913") @NotBlank @Pattern(regexp = "[0-9]{6}") String code,
        @Schema(description = "идентификатор приглашения (UUID) или null", example = "550e8400-e29b-41d4-a716-446655440000") @Pattern(regexp = "(?i)[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}") String inviteId,
        @Schema(description = "идентификатор аватар вида avatar-01…avatar-20 или null", example = "avatar-05") @Pattern(regexp = AVATAR_PATTERN) String avatar
    ) {
        /**
         * Совместимый конструктор запроса входа без аватара.
         *
         * @param code шестизначный код комнаты
         * @param inviteId идентификатор приглашения или null
         */
        public AccountJoinRequest(String code, String inviteId) { this(code, inviteId, null); }
    }

    /**
     * Результат входа в комнату: гостевая сессия, идентификатор игрока и токен доступа.
     * Токен подтверждается при последующих запросах гостя через decodeToken в LobbyService.
     *
     * @param session гостевая сессия комнаты
     * @param playerId идентификатор вошедшего игрока
     * @param token токен доступа гостя
     */
    @Schema(description = "Результат входа в комнату: гостевая сессия, идентификатор игрока и токен доступа. Токен подтверждается при последующих запросах гостя через decodeToken в LobbyService.")
    public record JoinResult(@Schema(description = "гостевая сессия комнаты") GuestSession session, @Schema(description = "идентификатор вошедшего игрока", example = "550e8400-e29b-41d4-a716-446655440000") UUID playerId, @Schema(description = "токен доступа гостя", example = "player-token-example") String token) {}
}
