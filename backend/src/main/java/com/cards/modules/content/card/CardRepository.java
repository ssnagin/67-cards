package com.cards.modules.content.card;

import java.util.Collection;
import java.util.List;

import org.springframework.data.mongodb.repository.MongoRepository;

/**
 * Репозиторий карточек колод (MongoDB, коллекция {@code cards}). Выборки и удаления
 * привязаны к колоде через {@code deckId} (проиндексировано); проверка владения
 * колодой выполняется на уровне сервиса.
 */
public interface CardRepository extends MongoRepository<Card, String> {
    /**
     * Возвращает все карточки указанной колоды.
     *
     * @param deckId идентификатор колоды
     * @return список карточек колоды
     */
    List<Card> findByDeckId(String deckId);

    /**
     * Возвращает количество карточек в колоде.
     *
     * @param deckId идентификатор колоды
     * @return число карточек колоды
     */
    long countByDeckId(String deckId);

    /**
     * Удаляет все карточки одной колоды (используется при удалении колоды).
     *
     * @param deckId идентификатор удаляемой колоды
     */
    void deleteByDeckId(String deckId);

    /**
     * Удаляет карточки нескольких колод одним запросом (массовое удаление содержимого).
     *
     * @param deckIds идентификаторы удаляемых колод
     */
    void deleteByDeckIdIn(Collection<String> deckIds);
}
