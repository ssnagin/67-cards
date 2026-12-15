package com.cards.modules.content.card;

import java.util.List;
import java.util.Comparator;

import org.springframework.stereotype.Service;

import com.cards.commons.web.NotFoundException;
import com.cards.modules.content.access.AccessService;
import com.cards.modules.content.deck.DeckService;

import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
public class CardService {
    private final CardRepository cardRepository;
    private final AccessService accessService;
    private final DeckService deckService;

    public Card create(String deckId, Long userId, Card card) {
        accessService.getDeckForWrite(deckId, userId);
        // id назначается Mongo, а не клиентом
        card.setId(null);
        card.setDeckId(deckId);
        Card saved = cardRepository.save(card);
        deckService.recordCardEdit(deckId, userId);
        return saved;
    }

    public List<Card> createBatch(String deckId, Long userId, List<Card> cards) {
        accessService.getDeckForWrite(deckId, userId);
        // Client identifiers never determine MongoDB document identities.
        cards.forEach(card -> { card.setId(null); card.setDeckId(deckId); });
        List<Card> saved = cardRepository.saveAll(cards);
        deckService.recordCardEdit(deckId, userId);
        return saved;
    }

    public List<Card> list(String deckId, Long userId) {
        accessService.getDeckForRead(deckId, userId);
        // Стабильная сортировка сохраняет исходный порядок карточек без позиции.
        return cardRepository.findByDeckId(deckId).stream()
            .sorted(Comparator.comparing(Card::getPosition, Comparator.nullsLast(Comparator.naturalOrder())))
            .toList();
    }

    public Card get(String deckId, String cardId, Long userId) {
        accessService.getDeckForRead(deckId, userId);
        return getOwnedCard(deckId, cardId);
    }

    public Card update(String deckId, String cardId, Long userId, Card changes) {
        accessService.getDeckForWrite(deckId, userId);
        Card card = getOwnedCard(deckId, cardId);
        card.setFront(changes.getFront());
        card.setBack(changes.getBack());
        if (changes.isImageIdPresent()) card.setImageId(changes.getImageId());
        // Старые клиенты не передают варианты и не должны их удалять.
        if (changes.getQuizOptions() != null) {
            card.setQuizOptions(changes.getQuizOptions());
            card.setCorrectOption(changes.getCorrectOption());
        }
        // Older clients omit position; preserve the established order.
        if (changes.getPosition() != null) card.setPosition(changes.getPosition());
        // Старые клиенты не передают глубину и не должны сбрасывать вложенность.
        if (changes.getDepth() != null) card.setDepth(changes.getDepth());
        Card saved = cardRepository.save(card);
        deckService.recordCardEdit(deckId, userId);
        return saved;
    }

    public void delete(String deckId, String cardId, Long userId) {
        accessService.getDeckForWrite(deckId, userId);
        cardRepository.delete(getOwnedCard(deckId, cardId));
        deckService.recordCardEdit(deckId, userId);
    }

    /**
     * Карточка должна существовать и принадлежать указанной колоде.
     */
    private Card getOwnedCard(String deckId, String cardId) {
        return cardRepository.findById(cardId)
            .filter(card -> deckId.equals(card.getDeckId()))
            .orElseThrow(() -> new NotFoundException("Карточка не найдена: " + cardId));
    }
}
