package com.cards.modules.games.model;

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
    private LobbyModels() {}

    /**
     * Статус сессии лобби. LOBBY — комната активна и принимает игроков; EXPIRED — приглашение
     * истекло (вычисляется по моменту истечения, вход возвращает HTTP 410 GONE); CLOSED —
     * комната закрыта; KICKED — гостевую сессию удалили из комнаты; RUNNING — раунд идёт;
     * FINISHED — игра завершена.
     */
    public enum Status { LOBBY, EXPIRED, CLOSED, KICKED, RUNNING, FINISHED }

    private static final String AVATAR_PATTERN = "avatar-(0[1-9]|1[0-9]|20)";

    /**
     * Игрок в лобби: идентификатор, отображаемое имя и аватар (одна из 20 predefined-картинок).
     * Имя валидируется на клиенте; аватар выбирается из фиксированного набора.
     *
     * @param id идентификатор игрока
     * @param name имя игрока (до 80 символов)
     * @param avatar идентификатор аватар вида avatar-01…avatar-20 или null
     */
    public record Player(UUID id, String name, String avatar) {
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
    public record HostSession(UUID id, String code, UUID inviteId, List<Player> players, Status status) {}

    /**
     * Краткое представление активной комнаты для списка доступных сессий:
     * заголовок, код входа и количество игроков без состава и статуса.
     *
     * @param id идентификатор сессии
     * @param title заголовок события
     * @param code шестизначный код входа
     * @param playerCount количество игроков в комнате
     */
    public record ActiveSession(UUID id, String title, String code, int playerCount) {}

    /**
     * Гостевая сессия: то, что видит игрок после входа по коду или приглашению —
     * список игроков комнаты и её статус. Используется гостями до старта раунда.
     *
     * @param id идентификатор сессии
     * @param players список игроков в комнате
     * @param status текущий статус сессии
     */
    public record GuestSession(UUID id, List<Player> players, Status status) {}

    /**
     * Запрос входа гостя в комнату: шестизначный код, имя игрока и опционально
     * приглашение с аватаром. Код и имя обязательны, inviteId и avatar — нет.
     *
     * @param code шестизначный код комнаты
     * @param name имя игрока (до 80 символов)
     * @param inviteId идентификатор приглашения (UUID) или null
     * @param avatar идентификатор аватар вида avatar-01…avatar-20 или null
     */
    public record JoinRequest(
        @NotBlank @Pattern(regexp = "[0-9]{6}") String code,
        @NotBlank @Size(max = 80) String name,
        @Pattern(regexp = "(?i)[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}") String inviteId,
        @Pattern(regexp = AVATAR_PATTERN) String avatar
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
    public record AccountJoinRequest(
        @NotBlank @Pattern(regexp = "[0-9]{6}") String code,
        @Pattern(regexp = "(?i)[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}") String inviteId,
        @Pattern(regexp = AVATAR_PATTERN) String avatar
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
    public record JoinResult(GuestSession session, UUID playerId, String token) {}
}
