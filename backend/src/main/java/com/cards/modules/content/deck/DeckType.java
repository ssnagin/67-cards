package com.cards.modules.content.deck;

/**
 * Игровой режим (тип) колоды. {@code NORMAL} — обычная колода без игрового режима:
 * переключить режим на NORMAL или с NORMAL нельзя; {@code QUIZ} — колода для этапа «Викторина»;
 * {@code JEOPARDY} — колода «Своя игра» с категориями и игровым полем.
 */
public enum DeckType { NORMAL, QUIZ, JEOPARDY }
