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

    private AvatarRegistry() {}

    public static void put(UUID playerId, String avatar) {
        if (playerId != null && avatar != null && !avatar.isBlank()) AVATARS.put(playerId, avatar);
    }

    public static String get(UUID playerId) {
        return playerId == null ? null : AVATARS.get(playerId);
    }

    public static void remove(UUID playerId) {
        if (playerId != null) AVATARS.remove(playerId);
    }
}
