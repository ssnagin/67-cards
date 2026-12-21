package com.cards.modules.content.access;

import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;

import com.cards.modules.content.deck.Deck;
import com.cards.modules.content.deck.DeckRepository;
import com.cards.commons.web.NotFoundException;

import lombok.RequiredArgsConstructor;

/**
 * Единая точка получения колод и разграничения прав доступа к ним. Чтение
 * доступно владельцу и любому пользователю для публичных колод, запись —
 * только владельцу. При отсутствии колоды выбрасывается {@link NotFoundException},
 * при отсутствии прав — {@link AccessDeniedException}. Зависимости внедряются
 * конструктором, сгенерированным Lombok-аннотацией {@code @RequiredArgsConstructor}.
 */
@Service
@RequiredArgsConstructor
public class AccessService {
    private final DeckRepository deckRepository;

    /**
     * Находит колоду по идентификатору без проверки прав доступа.
     *
     * @param deckId идентификатор колоды
     * @return найденная колода
     * @throws NotFoundException если колода не найдена
     */
    public Deck getDeckOrThrow(String deckId) {
        return deckRepository.findById(deckId)
            .orElseThrow(() -> new NotFoundException("Колода не найдена: " + deckId));
    }

    /**
     * Возвращает колоду для чтения: приватная колода доступна только владельцу,
     * публичная — любому пользователю.
     *
     * @param deckId идентификатор колоды
     * @param userId идентификатор запрашивающего пользователя
     * @return колода, доступная для чтения
     * @throws NotFoundException     если колода не найдена
     * @throws AccessDeniedException если доступ к приватной колоде запрещён
     */
    public Deck getDeckForRead(String deckId, Long userId) {
        Deck deck = getDeckOrThrow(deckId);
        if (!deck.isPublic() && !deck.getOwnerId().equals(userId)) {
            throw new AccessDeniedException("Нет доступа к колоде");
        }
        return deck;
    }

    /**
     * Возвращает колоду для записи: изменять колоду может только её владелец.
     *
     * @param deckId идентификатор колоды
     * @param userId идентификатор пользователя
     * @return колода, доступная для записи
     * @throws NotFoundException     если колода не найдена
     * @throws AccessDeniedException если пользователь не является владельцем
     */
    public Deck getDeckForWrite(String deckId, Long userId) {
        Deck deck = getDeckOrThrow(deckId);
        if (!deck.getOwnerId().equals(userId)) {
            throw new AccessDeniedException("Только владелец может изменять колоду");
        }
        return deck;
    }
}
