package com.cards.modules.content.deck;

import java.time.Instant;
import java.util.List;

import org.springframework.dao.DataAccessException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.mongodb.core.FindAndModifyOptions;
import org.springframework.data.mongodb.core.MongoOperations;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.cards.commons.web.NotFoundException;
import com.cards.modules.content.card.CardRepository;
import com.cards.modules.content.access.AccessService;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * Сервис CRUD для колод: создание, чтение, точечное обновление, смена игрового
 * режима и удаление колоды вместе с карточками и категориями. Все операции
 * записи проверяют владение колодой через {@link AccessService}, а кэш недавних
 * колод сбрасывается при любых изменениях. Если колода не найдена, выбрасывается
 * {@link NotFoundException}. Зависимости внедряются конструктором, сгенерированным
 * Lombok-аннотацией {@code @RequiredArgsConstructor}.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class DeckService {
    private final DeckRepository deckRepository;
    private final CardRepository cardRepository;
    private final DeckCategoryRepository categories;
    private final AccessService accessService;
    private final MongoOperations mongo;
    private final RecentDecksCache recentDecks;
    private final DeckContentLock contentLock;

    /**
     * Создаёт новую колоду и сбрасывает кэш недавних колод владельца.
     *
     * @param ownerId идентификатор пользователя, который становится владельцем колоды
     * @param req     данные новой колоды (заголовок, тип, описание, признак публичности)
     * @return сохранённая колода
     */
    public Deck create(Long ownerId, CreateDeckRequest req) {
        Instant now = Instant.now();
        Deck deck = new Deck();
        deck.setOwnerId(ownerId);
        deck.setTitle(req.title());
        deck.setType(req.type() == null ? DeckType.NORMAL : req.type());
        deck.setDescription(req.description());
        deck.setPublic(req.isPublic());
        deck.setCreatedAt(now);
        deck.setUpdatedAt(now);
        Deck saved = deckRepository.save(deck);
        recentDecks.invalidate(ownerId);
        return saved;
    }

    /**
     * Возвращает постраничный список колод пользователя. Первая страница берётся
     * из кэша недавних колод, остальные страницы читаются напрямую из базы.
     *
     * @param ownerId  идентификатор владельца
     * @param pageable параметры постраничной выборки
     * @return страница колод пользователя
     */
    public Page<Deck> listMine(Long ownerId, Pageable pageable) {
        if (RecentDecksCache.PAGE.equals(pageable)) {
            return recentDecks.getOrLoad(ownerId, () -> deckRepository.findByOwnerId(ownerId, pageable));
        }
        return deckRepository.findByOwnerId(ownerId, pageable);
    }

    /**
     * Возвращает колоду для чтения. Проверка прав: публичная колода доступна
     * всем, приватная — только владельцу (иначе выбрасывается
     * {@code AccessDeniedException}).
     *
     * @param deckId идентификатор колоды
     * @param userId идентификатор запрашивающего пользователя
     * @return колода
     * @throws NotFoundException если колода не найдена
     */
    public Deck get(String deckId, Long userId) {
        return accessService.getDeckForRead(deckId, userId);
    }

    /**
     * Обновляет заголовок, описание и признак публичности колоды.
     * Требуется право владельца на запись.
     *
     * @param deckId идентификатор колоды
     * @param userId идентификатор пользователя-владельца
     * @param req    новые значения полей колоды
     * @return обновлённая колода
     * @throws NotFoundException если колода не найдена
     */
    public Deck update(String deckId, Long userId, UpdateDeckRequest req) {
        return updateFields(deckId, userId, new Update()
            .set("title", req.title())
            .set("description", req.description())
            .set("isPublic", req.isPublic()));
    }

    /**
     * Переименовывает колоду. Требуется право владельца на запись.
     *
     * @param deckId идентификатор колоды
     * @param userId идентификатор пользователя-владельца
     * @param title  новый заголовок колоды
     * @return обновлённая колода
     * @throws NotFoundException если колода не найдена
     */
    public Deck rename(String deckId, Long userId, String title) {
        return updateFields(deckId, userId, new Update().set("title", title));
    }

    /**
     * Переключает игровой режим колоды. Изменение режима никогда не перезаписывает
     * и не удаляет содержимое карточек. Требуется право владельца на запись.
     *
     * @param deckId  идентификатор колоды
     * @param userId  идентификатор пользователя-владельца
     * @param request новый заголовок и игровой режим
     * @return обновлённая колода
     * @throws IllegalArgumentException если текущий или запрашиваемый режим — NORMAL
     * @throws NotFoundException         если колода не найдена
     */
    @Transactional
    public Deck updateGameMode(String deckId, Long userId, GameModeRequest request) {
        contentLock.lock(deckId);
        Deck existing = accessService.getDeckForWrite(deckId, userId);
        if (existing.getType() == DeckType.NORMAL || request.type() == DeckType.NORMAL) {
            throw new IllegalArgumentException("Выберите игровой режим для игровой коллекции");
        }
        // Changing the mode never rewrites or removes existing card content.
        return updateFields(deckId, userId, new Update().set("title", request.title()).set("type", request.type()));
    }

    /**
     * Фиксирует время правки содержимого колоды, обновляя поле {@code updatedAt}
     * через {@code $max}, чтобы параллельное редактирование не затирало более
     * свежую дату. Ошибка обновления даты только логируется и не прерывает
     * работу: карточка к этому моменту уже сохранена. Сбрасывает кэш недавних колод.
     *
     * @param deckId  идентификатор колоды
     * @param ownerId идентификатор владельца колоды
     */
    public void recordCardEdit(String deckId, Long ownerId) {
        try {
            mongo.updateFirst(ownedDeck(deckId, ownerId), new Update().max("updatedAt", Instant.now()), Deck.class);
        } catch (DataAccessException failure) {
            // Карточка уже сохранена. Ошибка даты не должна провоцировать повторное создание карточки.
            log.warn("Could not update the edit timestamp of deck {}", deckId, failure);
        }
        recentDecks.invalidate(ownerId);
    }

    /**
     * Точечно обновляет переданные поля колоды и её {@code updatedAt}. Перед
     * изменением проверяется право владельца на запись; запрос фильтруется по
     * владельцу, чтобы изменение не могло задеть чужую колоду.
     *
     * @param deckId идентификатор колоды
     * @param userId идентификатор пользователя-владельца
     * @param fields набор изменений полей для применения
     * @return обновлённая колода
     * @throws NotFoundException если колода не найдена
     */
    private Deck updateFields(String deckId, Long userId, Update fields) {
        accessService.getDeckForWrite(deckId, userId);
        // Изменяем только нужные поля, чтобы параллельная правка карточки сохранила свою дату.
        Deck updated = mongo.findAndModify(ownedDeck(deckId, userId), fields.max("updatedAt", Instant.now()),
            FindAndModifyOptions.options().returnNew(true), Deck.class);
        if (updated == null) throw new NotFoundException("Колода не найдена: " + deckId);
        recentDecks.invalidate(userId);
        return updated;
    }

    /**
     * Собирает запрос к MongoDB по идентификатору колоды и её владельцу.
     * Инвариант: операции записи всегда ограничены колодой своего владельца.
     *
     * @param deckId  идентификатор колоды
     * @param ownerId идентификатор владельца
     * @return запрос с фильтром по {@code id} и {@code ownerId}
     */
    private Query ownedDeck(String deckId, Long ownerId) {
        return Query.query(Criteria.where("id").is(deckId).and("ownerId").is(ownerId));
    }

    /**
     * Удаляет колоду вместе со всеми её карточками и категориями в одной
     * транзакции. Требуется право владельца на запись. Сбрасывает кэш недавних колод.
     *
     * @param deckId идентификатор удаляемой колоды
     * @param userId идентификатор пользователя-владельца
     * @throws NotFoundException если колода не найдена
     */
    @Transactional
    public void delete(String deckId, Long userId) {
        contentLock.lock(deckId);
        accessService.getDeckForWrite(deckId, userId);
        cardRepository.deleteByDeckId(deckId);
        categories.deleteByDeckId(deckId);
        deckRepository.deleteById(deckId);
        recentDecks.invalidate(userId);
    }

    /**
     * Удаляет всё содержимое всех колод пользователя (карточки, категории, сами
     * колоды) в одной транзакции. Идентификаторы колод сортируются, чтобы
     * блокировки содержимого захватывались в едином порядке. Сбрасывает кэш
     * недавних колод.
     *
     * @param ownerId идентификатор пользователя, чьё содержимое удаляется
     */
    @Transactional
    public void deleteOwnedContent(Long ownerId) {
        List<String> deckIds = deckRepository.findByOwnerId(ownerId).stream()
            .map(Deck::getId)
            .sorted()
            .toList();
        deckIds.forEach(contentLock::lock);
        if (!deckIds.isEmpty()) {
            cardRepository.deleteByDeckIdIn(deckIds);
            categories.deleteByDeckIdIn(deckIds);
            deckRepository.deleteAllById(deckIds);
        }
        recentDecks.invalidate(ownerId);
    }
}
