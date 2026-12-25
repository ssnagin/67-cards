package com.cards.modules.games.engine;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Временное хранение выбранных аватаров игроков в памяти процесса.
 * Намеренно не пишется в БД: после перезапуска backend фронтенд подставит
 * стабильный запасной аватар по имени/ID игрока.
 */
public final class AvatarRegistry {
    private static final Map<UUID, String> AVATARS = new ConcurrentHashMap<>();

    /** Утилитарный класс: создание экземпляров запрещено, все операции статические. */
    private AvatarRegistry() {}

    /**
     * Сохраняет аватар игрока в реестре. Пустые и невалидные значения игнорируются,
     * запись идемпотентна — повторный вызов перезаписывает предыдущее значение.
     *
     * @param playerId идентификатор игрока; {@code null} — запись пропускается
     * @param avatar   строка аватара; {@code null} или пустая — запись пропускается
     */
    public static void put(UUID playerId, String avatar) {
        if (playerId != null && avatar != null && !avatar.isBlank()) AVATARS.put(playerId, avatar);
    }

    /**
     * Возвращает сохранённый аватар игрока.
     *
     * @param playerId идентификатор игрока
     * @return аватар игрока или {@code null}, если запись отсутствует или playerId равен {@code null}
     */
    public static String get(UUID playerId) {
        return playerId == null ? null : AVATARS.get(playerId);
    }

    /**
     * Удаляет аватар игрока из реестра. Отсутствует ключ — операция молча игнорируется.
     *
     * @param playerId идентификатор игрока; {@code null} — удаление пропускается
     */
    public static void remove(UUID playerId) {
        if (playerId != null) AVATARS.remove(playerId);
    }
}
