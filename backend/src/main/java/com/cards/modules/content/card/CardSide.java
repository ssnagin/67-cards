package com.cards.modules.content.card;

import java.util.List;

import org.springframework.data.annotation.TypeAlias;

import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * Сторона карточки — упорядоченный набор блоков контента, образующих вопрос или ответ.
 * Встраивается в документ карточки и хранится внутри него.
 */
@Getter
@Setter
@NoArgsConstructor
@TypeAlias("com.cards.content.card.CardSide")
public class CardSide {
    /** Блоки контента стороны в порядке отображения. */
    private List<ContentBlock> blocks;
}
