package com.cards.modules.content.deck;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * Игровой режим (тип) колоды. {@code NORMAL} — обычная колода без игрового режима:
 * переключить режим на NORMAL или с NORMAL нельзя; {@code QUIZ} — колода для этапа «Викторина»;
 * {@code JEOPARDY} — колода «Своя игра» с категориями и игровым полем.
 */
@Schema(description = "Игровой режим колоды: NORMAL — обычная колода, QUIZ — викторина, JEOPARDY — «Своя игра».")
public enum DeckType {
    /** Обычная колода без игрового режима. */
    @Schema(description = "Обычная колода без игрового режима")
    NORMAL,
    /** Колода для этапа «Викторина». */
    @Schema(description = "Колода для этапа «Викторина»")
    QUIZ,
    /** Колода для этапа «Своя игра». */
    @Schema(description = "Колода для этапа «Своя игра»")
    JEOPARDY
}
