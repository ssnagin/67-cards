package com.cards.modules.content.deck;

import java.util.List;
import org.springframework.data.mongodb.repository.MongoRepository;

/**
 * Репозиторий категорий колод (MongoDB, коллекция {@code deck_categories}).
 * Все выборки и удаления ограничены колодой через {@code deckId}; проверка
 * владения колодой выполняется на уровне сервиса.
 */
public interface DeckCategoryRepository extends MongoRepository<DeckCategory, String> {
    /**
     * Возвращает категории колоды, отсортированные по позиции, а при совпадении
     * позиций — по идентификатору.
     *
     * @param deckId идентификатор колоды
     * @return список категорий колоды в порядке сортировки
     */
    List<DeckCategory> findByDeckIdOrderByPositionAscIdAsc(String deckId);

    /**
     * Удаляет все категории одной колоды (используется при удалении колоды).
     *
     * @param deckId идентификатор удаляемой колоды
     */
    void deleteByDeckId(String deckId);

    /**
     * Удаляет категории нескольких колод одним запросом (массовое удаление содержимого).
     *
     * @param deckIds идентификаторы удаляемых колод
     */
    void deleteByDeckIdIn(java.util.Collection<String> deckIds);
}
