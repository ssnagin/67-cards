package com.cards.modules.games.model.play;

import java.util.UUID;

/**
 * Лёгкая ссылка на изображение, показываемое во время раунда (вопрос, лот аукциона, фон).
 * Фронтенд собирает адрес загрузки по области и идентификатору,
 * поэтому само изображение в игровом представлении не передаётся.
 *
 * @param scope область хранения в виде {@code events/<UUID>} или {@code decks/<идентификатор>}
 * @param id идентификатор изображения внутри области
 */
public record ImageRef(String scope, UUID id) {}
