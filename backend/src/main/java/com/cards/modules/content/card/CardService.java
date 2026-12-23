package com.cards.modules.content.card;

import java.util.List;
import java.util.Comparator;

import org.springframework.stereotype.Service;

import com.cards.commons.web.NotFoundException;
import com.cards.modules.content.access.AccessService;
import com.cards.modules.content.deck.DeckService;
import com.cards.modules.content.deck.DeckContentLock;
import org.springframework.transaction.annotation.Transactional;

import lombok.RequiredArgsConstructor;

/**
 * Сервис CRUD для карточек колод: создание (по одной и пачкой), чтение,
 * обновление, удаление и выдача списка категорий. Все операции записи выполняются
 * под блокировкой содержимого колоды и требуют права владельца; чтение — по
 * правилам {@link AccessService}. Карточка ищется строго внутри своей колоды,
 * иначе выбрасывается {@link NotFoundException}. Зависимости внедряются
 * конструктором, сгенерированным Lombok-аннотацией {@code @RequiredArgsConstructor}.
 */
@Service
@RequiredArgsConstructor
public class CardService {
    private final CardRepository cardRepository;
    private final AccessService accessService;
    private final DeckService deckService;
    private final com.cards.modules.content.deck.DeckCategoryRepository categories;
    private final DeckContentLock contentLock;

    /**
     * Возвращает список категорий колоды. Если у колоды задан собственный порядок
     * категорий ({@code categoryOrder}), результат сортируется по нему; категории,
     * отсутствующие в этом порядке, уходят в конец.
     *
     * @param deckId идентификатор колоды
     * @param userId идентификатор пользователя, запрашивающего чтение
     * @return список категорий колоды
     * @throws NotFoundException если колода не найдена
     */
    public java.util.List<com.cards.modules.content.deck.DeckCategory> categories(String deckId, Long userId) {
        var deck = accessService.getDeckForRead(deckId, userId);
        var result = new java.util.ArrayList<>(categories.findByDeckIdOrderByPositionAscIdAsc(deckId));
        if (deck.getCategoryOrder() != null) {
            var positions = new java.util.HashMap<String, Integer>();
            for (int i = 0; i < deck.getCategoryOrder().size(); i++) positions.put(deck.getCategoryOrder().get(i), i);
            result.sort(Comparator.comparingInt(category -> positions.getOrDefault(category.id(), Integer.MAX_VALUE)));
        }
        return result;
    }
    /**
     * Проверяет, что указанная категория карточки существует и принадлежит
     * именно этой колоде.
     *
     * @param deckId идентификатор колоды
     * @param card   карточка с заполненным {@code categoryId} или {@code null}
     * @throws IllegalArgumentException если категория не принадлежит колоде
     */
    private void validateCategory(String deckId, Card card) {
        if (card.getCategoryId() != null && categories.findById(card.getCategoryId()).filter(category -> deckId.equals(category.deckId())).isEmpty()) throw new IllegalArgumentException("Категория не принадлежит коллекции");
    }

    /**
     * Создаёт карточку в колоде. Идентификатор назначается MongoDB, клиентский
     * сбрасывается; после сохранения обновляется время правки колоды.
     *
     * @param deckId идентификатор колоды
     * @param userId идентификатор пользователя-владельца
     * @param card   данные новой карточки
     * @return сохранённая карточка
     * @throws NotFoundException если колода не найдена
     */
    @Transactional
    public Card create(String deckId, Long userId, Card card) {
        contentLock.lock(deckId);
        accessService.getDeckForWrite(deckId, userId);
        // id назначается Mongo, а не клиентом
        card.setId(null);
        card.setDeckId(deckId);
        validateCategory(deckId, card);
        Card saved = cardRepository.save(card);
        deckService.recordCardEdit(deckId, userId);
        return saved;
    }

    /**
     * Массово создаёт карточки в колоде: клиентские идентификаторы сбрасываются,
     * проверяется принадлежность категорий, обновляется время правки колоды.
     *
     * @param deckId идентификатор колоды
     * @param userId идентификатор пользователя-владельца
     * @param cards  список новых карточек
     * @return список сохранённых карточек
     * @throws NotFoundException если колода не найдена
     */
    @Transactional
    public List<Card> createBatch(String deckId, Long userId, List<Card> cards) {
        contentLock.lock(deckId);
        accessService.getDeckForWrite(deckId, userId);
        // Client identifiers never determine MongoDB document identities.
        cards.forEach(card -> { card.setId(null); card.setDeckId(deckId); validateCategory(deckId, card); });
        List<Card> saved = cardRepository.saveAll(cards);
        deckService.recordCardEdit(deckId, userId);
        return saved;
    }

    /**
     * Возвращает карточки колоды, отсортированные по позиции; карточки без
     * позиции сохраняют исходный порядок (стабильная сортировка).
     *
     * @param deckId идентификатор колоды
     * @param userId идентификатор пользователя, запрашивающего чтение
     * @return список карточек колоды
     * @throws NotFoundException если колода не найдена
     */
    public List<Card> list(String deckId, Long userId) {
        accessService.getDeckForRead(deckId, userId);
        // Стабильная сортировка сохраняет исходный порядок карточек без позиции.
        return cardRepository.findByDeckId(deckId).stream()
            .sorted(Comparator.comparing(Card::getPosition, Comparator.nullsLast(Comparator.naturalOrder())))
            .toList();
    }

    /**
     * Возвращает карточку после проверки права на чтение колоды.
     *
     * @param deckId идентификатор колоды
     * @param cardId идентификатор карточки
     * @param userId идентификатор пользователя, запрашивающего чтение
     * @return карточка
     * @throws NotFoundException если колода или карточка не найдены
     */
    public Card get(String deckId, String cardId, Long userId) {
        accessService.getDeckForRead(deckId, userId);
        return getOwnedCard(deckId, cardId);
    }

    /**
     * Обновляет поля карточки. Поля, не переданные клиентом (варианты квиза,
     * категория, позиция, глубина), сохраняются в прежнем виде, чтобы старые
     * клиенты не затирали существующие данные.
     *
     * @param deckId  идентификатор колоды
     * @param cardId  идентификатор карточки
     * @param userId  идентификатор пользователя-владельца
     * @param changes набор изменений карточки
     * @return обновлённая карточка
     * @throws NotFoundException если колода или карточка не найдены
     */
    @Transactional
    public Card update(String deckId, String cardId, Long userId, Card changes) {
        contentLock.lock(deckId);
        accessService.getDeckForWrite(deckId, userId);
        Card card = getOwnedCard(deckId, cardId);
        card.setFront(changes.getFront());
        card.setBack(changes.getBack());
        if (changes.isImageIdPresent()) card.setImageId(changes.getImageId());
        // Старые клиенты не передают варианты и не должны их удалять.
        if (changes.getQuizOptions() != null) {
            card.setQuizOptions(changes.getQuizOptions());
            card.setCorrectOption(changes.getCorrectOption());
            // Legacy clients do not know these fields and must not erase them.
            if (changes.getCorrectOptions() != null) card.setCorrectOptions(changes.getCorrectOptions());
            if (changes.getAnswerRule() != null) card.setAnswerRule(changes.getAnswerRule());
        }
        // Older clients omit position; preserve the established order.
        if (changes.isCategoryIdPresent()) { validateCategory(deckId, changes); card.setCategoryId(changes.getCategoryId()); }
        if (changes.getPoints() != null) card.setPoints(changes.getPoints());
        if (changes.getPosition() != null) card.setPosition(changes.getPosition());
        // Старые клиенты не передают глубину и не должны сбрасывать вложенность.
        if (changes.getDepth() != null) card.setDepth(changes.getDepth());
        Card saved = cardRepository.save(card);
        deckService.recordCardEdit(deckId, userId);
        return saved;
    }

    /**
     * Удаляет карточку из колоды после проверки права владельца и обновляет
     * время правки колоды.
     *
     * @param deckId идентификатор колоды
     * @param cardId идентификатор удаляемой карточки
     * @param userId идентификатор пользователя-владельца
     * @throws NotFoundException если колода или карточка не найдены
     */
    @Transactional
    public void delete(String deckId, String cardId, Long userId) {
        contentLock.lock(deckId);
        accessService.getDeckForWrite(deckId, userId);
        cardRepository.delete(getOwnedCard(deckId, cardId));
        deckService.recordCardEdit(deckId, userId);
    }

    /**
     * Карточка должна существовать и принадлежать указанной колоде.
     *
     * @param deckId идентификатор колоды
     * @param cardId идентификатор карточки
     * @return карточка, принадлежащая указанной колоде
     * @throws NotFoundException если карточка не найдена или не принадлежит колоде
     */
    private Card getOwnedCard(String deckId, String cardId) {
        return cardRepository.findById(cardId)
            .filter(card -> deckId.equals(card.getDeckId()))
            .orElseThrow(() -> new NotFoundException("Карточка не найдена: " + cardId));
    }
}
