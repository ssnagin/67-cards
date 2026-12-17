package com.cards.modules.content.card;

import java.util.List;

import org.springframework.data.annotation.TypeAlias;

import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Getter
@Setter
@NoArgsConstructor
@TypeAlias("com.cards.content.card.CardSide")
public class CardSide {
    private List<ContentBlock> blocks;
}
