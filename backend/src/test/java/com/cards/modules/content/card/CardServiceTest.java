package com.cards.modules.content.card;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.access.AccessDeniedException;

import com.cards.commons.web.NotFoundException;
import com.cards.modules.content.access.AccessService;
import com.cards.modules.content.deck.DeckService;
import com.cards.modules.content.deck.DeckContentLock;

/**
 * Проверки базового сценария обновления карточки без запуска MongoDB.
 */
@ExtendWith(MockitoExtension.class)
/**
 * Модульные тесты CardService: сохранение серверных id/deckId при обновлении,
 * работа с глубиной, проверка принадлежности карточки и прав на запись.
 */
class CardServiceTest {

    @Mock
    private CardRepository cardRepository;

    @Mock
    private AccessService accessService;

    @Mock
    private DeckService deckService;
    @Mock
    private DeckContentLock contentLock;

    @InjectMocks
    private CardService cardService;

    /** Проверяет замену сторон карточки без возможности подменить id и deckId из тела запроса. */
    @Test
    void updateReplacesSidesAndKeepsServerIdentity() {
        Card existing = card("deck-1", "card-1");
        when(cardRepository.findById("card-1")).thenReturn(Optional.of(existing));
        when(cardRepository.save(existing)).thenReturn(existing);

        Card changes = new Card();
        // Клиент не должен уметь переписать id и deckId через тело запроса.
        changes.setId("card-from-request");
        changes.setDeckId("deck-from-request");
        changes.setFront(side("Новый вопрос"));
        changes.setBack(side("Новый ответ"));

        Card updated = cardService.update("deck-1", "card-1", 42L, changes);

        assertSame(existing, updated);
        assertEquals("card-1", updated.getId());
        assertEquals("deck-1", updated.getDeckId());
        assertEquals("Новый вопрос", updated.getFront().getBlocks().get(0).getContent());
        assertEquals("Новый ответ", updated.getBack().getBlocks().get(0).getContent());
        verify(accessService).getDeckForWrite("deck-1", 42L);
        verify(cardRepository).save(existing);
    }

    /** Проверяет сохранение ненулевой глубины и корневого уровня 0. */
    @Test
    void updateSavesDepthIncludingRootLevel() {
        Card existing = card("deck-1", "card-1");
        existing.setDepth(1);
        when(cardRepository.findById("card-1")).thenReturn(Optional.of(existing));
        when(cardRepository.save(existing)).thenReturn(existing);

        Card changes = new Card();
        changes.setDepth(3);
        assertEquals(3, cardService.update("deck-1", "card-1", 42L, changes).getDepth());
        changes.setDepth(0);
        assertEquals(0, cardService.update("deck-1", "card-1", 42L, changes).getDepth());
    }

    /** Проверяет сохранение прежней глубины, если клиент не передал поле depth. */
    @Test
    void updateWithoutDepthPreservesExistingDepth() {
        Card existing = card("deck-1", "card-1");
        existing.setDepth(2);
        when(cardRepository.findById("card-1")).thenReturn(Optional.of(existing));
        when(cardRepository.save(existing)).thenReturn(existing);

        assertEquals(2, cardService.update("deck-1", "card-1", 42L, new Card()).getDepth());
    }

    /** Проверяет NotFoundException для карточки из другой колоды без сохранения. */
    @Test
    void updateRejectsCardFromAnotherDeck() {
        when(cardRepository.findById("card-1")).thenReturn(Optional.of(card("deck-2", "card-1")));

        assertThrows(NotFoundException.class,
            () -> cardService.update("deck-1", "card-1", 42L, new Card()));

        verify(cardRepository, never()).save(any());
    }

    /** Проверяет проброс AccessDeniedException до обращения к репозиторию карточек. */
    @Test
    void updateStopsWhenUserCannotWriteDeck() {
        doThrow(new AccessDeniedException("Только владелец может изменять колоду"))
            .when(accessService).getDeckForWrite("deck-1", 42L);

        assertThrows(AccessDeniedException.class,
            () -> cardService.update("deck-1", "card-1", 42L, new Card()));

        verifyNoInteractions(cardRepository);
    }

    /**
     * Создаёт тестовую карточку с текстовыми сторонами.
     *
     * @param deckId идентификатор колоды
     * @param id идентификатор карточки
     * @return карточка для теста
     */
    private static Card card(String deckId, String id) {
        Card card = new Card();
        card.setId(id);
        card.setDeckId(deckId);
        card.setFront(side("Вопрос"));
        card.setBack(side("Ответ"));
        return card;
    }

    /**
     * Создаёт сторону карточки с одним текстовым блоком.
     *
     * @param text текст блока
     * @return сторона карточки
     */
    private static CardSide side(String text) {
        ContentBlock block = new ContentBlock();
        block.setType("text");
        block.setContent(text);

        CardSide side = new CardSide();
        side.setBlocks(List.of(block));
        return side;
    }
}
