package com.cards.modules.content.deck;

import java.util.List;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.mongodb.repository.MongoRepository;

/**
 * Репозиторий колод (MongoDB, коллекция {@code decks}). Запросы выборки всегда
 * фильтруются по {@code ownerId}, поэтому результаты ограничены колодами своего
 * владельца; этот признак используется сервисами при проверке прав доступа.
 */
public interface DeckRepository extends MongoRepository<Deck, String> {
    /**
     * Возвращает постраничный список колод пользователя.
     *
     * @param ownerId  идентификатор владельца
     * @param pageable параметры постраничной выборки
     * @return страница колод пользователя
     */
    Page<Deck> findByOwnerId(Long ownerId, Pageable pageable);

    /**
     * Возвращает все колоды пользователя без пагинации.
     *
     * @param ownerId идентификатор владельца
     * @return список колод пользователя
     */
    List<Deck> findByOwnerId(Long ownerId);

    /**
     * Возвращает только публичные колоды пользователя.
     *
     * @param ownerId идентификатор владельца
     * @return список публичных колод пользователя
     */
    List<Deck> findByOwnerIdAndIsPublicTrue(Long ownerId);

    /**
     * Проверяет владение: существует ли колода с указанным идентификатором
     * и принадлежит ли она данному пользователю.
     *
     * @param id      идентификатор колоды
     * @param ownerId идентификатор пользователя
     * @return {@code true}, если колода существует и принадлежит пользователю
     */
    boolean existsByIdAndOwnerId(String id, Long ownerId);
}