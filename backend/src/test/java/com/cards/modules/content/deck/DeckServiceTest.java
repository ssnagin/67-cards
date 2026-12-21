package com.cards.modules.content.deck;

import com.cards.modules.content.access.AccessService;
import com.cards.modules.content.card.CardRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
/**
 * Модульные тесты DeckService: выбор типа колоды по умолчанию и порядок
 * удаления карточек и колод при удалении контента аккаунта.
 */
class DeckServiceTest {
    @Mock
    private DeckRepository deckRepository;
    @Mock
    private CardRepository cardRepository;
    @Mock
    private DeckCategoryRepository categories;
    @Mock
    private AccessService accessService;
    @Mock
    private RecentDecksCache recentDecks;
    @Mock
    private DeckContentLock contentLock;
    @InjectMocks
    private DeckService deckService;

    /** Проверяет значение NORMAL по умолчанию и сохранение явно переданного QUIZ. */
    @Test
    void createsNormalDeckByDefaultAndKeepsExplicitQuizType() {
        when(deckRepository.save(any(Deck.class))).thenAnswer(invocation -> invocation.getArgument(0));

        assertEquals(DeckType.NORMAL, deckService.create(42L,
            new CreateDeckRequest("Обычная коллекция", null, false, null)).getType());
        assertEquals(DeckType.QUIZ, deckService.create(42L,
            new CreateDeckRequest("Викторина", null, false, DeckType.QUIZ)).getType());
    }

    /** Проверяет, что карточки удаляются до самих колод владельца. */
    @Test
    void deletesCardsBeforeDecksOwnedByTheAccount() {
        var deck = new Deck();
        deck.setId("owned-deck");
        when(deckRepository.findByOwnerId(42L)).thenReturn(List.of(deck));

        deckService.deleteOwnedContent(42L);

        var order = inOrder(cardRepository, deckRepository);
        order.verify(cardRepository).deleteByDeckIdIn(List.of("owned-deck"));
        order.verify(deckRepository).deleteAllById(List.of("owned-deck"));
    }

    /** Проверяет отсутствие обращений к репозиторию карточек у аккаунта без колод. */
    @Test
    void skipsDeletionForAccountWithoutDecks() {
        when(deckRepository.findByOwnerId(42L)).thenReturn(List.of());

        deckService.deleteOwnedContent(42L);

        verifyNoInteractions(cardRepository);
        verify(deckRepository, never()).deleteAllById(any());
    }
}
