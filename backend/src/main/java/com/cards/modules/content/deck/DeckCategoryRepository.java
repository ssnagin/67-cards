package com.cards.modules.content.deck;

import java.util.List;
import org.springframework.data.mongodb.repository.MongoRepository;

public interface DeckCategoryRepository extends MongoRepository<DeckCategory, String> {
    List<DeckCategory> findByDeckIdOrderByPositionAscIdAsc(String deckId);
    void deleteByDeckId(String deckId);
    void deleteByDeckIdIn(java.util.Collection<String> deckIds);
}
