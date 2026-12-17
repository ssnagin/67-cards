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

    public Page<Deck> listMine(Long ownerId, Pageable pageable) {
        if (RecentDecksCache.PAGE.equals(pageable)) {
            return recentDecks.getOrLoad(ownerId, () -> deckRepository.findByOwnerId(ownerId, pageable));
        }
        return deckRepository.findByOwnerId(ownerId, pageable);
    }

    public Deck get(String deckId, Long userId) {
        return accessService.getDeckForRead(deckId, userId);
    }

    public Deck update(String deckId, Long userId, UpdateDeckRequest req) {
        return updateFields(deckId, userId, new Update()
            .set("title", req.title())
            .set("description", req.description())
            .set("isPublic", req.isPublic()));
    }

    public Deck rename(String deckId, Long userId, String title) {
        return updateFields(deckId, userId, new Update().set("title", title));
    }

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

    public void recordCardEdit(String deckId, Long ownerId) {
        try {
            mongo.updateFirst(ownedDeck(deckId, ownerId), new Update().max("updatedAt", Instant.now()), Deck.class);
        } catch (DataAccessException failure) {
            // Карточка уже сохранена. Ошибка даты не должна провоцировать повторное создание карточки.
            log.warn("Could not update the edit timestamp of deck {}", deckId, failure);
        }
        recentDecks.invalidate(ownerId);
    }

    private Deck updateFields(String deckId, Long userId, Update fields) {
        accessService.getDeckForWrite(deckId, userId);
        // Изменяем только нужные поля, чтобы параллельная правка карточки сохранила свою дату.
        Deck updated = mongo.findAndModify(ownedDeck(deckId, userId), fields.max("updatedAt", Instant.now()),
            FindAndModifyOptions.options().returnNew(true), Deck.class);
        if (updated == null) throw new NotFoundException("Колода не найдена: " + deckId);
        recentDecks.invalidate(userId);
        return updated;
    }

    private Query ownedDeck(String deckId, Long ownerId) {
        return Query.query(Criteria.where("id").is(deckId).and("ownerId").is(ownerId));
    }

    @Transactional
    public void delete(String deckId, Long userId) {
        contentLock.lock(deckId);
        accessService.getDeckForWrite(deckId, userId);
        cardRepository.deleteByDeckId(deckId);
        categories.deleteByDeckId(deckId);
        deckRepository.deleteById(deckId);
        recentDecks.invalidate(userId);
    }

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
