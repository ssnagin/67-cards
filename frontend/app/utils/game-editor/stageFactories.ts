/**
 * Фабрики этапов по умолчанию для каждого типа игры (викторина, своя игра, рынок,
 * рулетка, кейс, аукцион) и дефолты вложенных настроек. Каждая фабрика возвращает
 * новый объект с новым UUID — этапы не делят между собой id и вложенные массивы.
 */
import type { Card } from '../../types/content/card'
import type { DynamicBalance, GameStage } from '../../types/content/game'

// Каждая фабрика создаёт независимый объект: вложенные массивы и секторы не разделяются между этапами.
export type StageDeck = { id: string; title: string }

/** Значения динамического баланса по умолчанию; используются и при создании, и как база сравнения. */
export function defaultDynamicBalance(): DynamicBalance {
  return {
    enabled: false,
    leaderPenalties: [15, 10, 5],
    trailingBonuses: [50, 25, 15],
    reductionEnabled: false,
    leadThresholdPercent: null,
    reductionFaces: 1,
  }
}

/** Этап-викторина из колоды автора: заголовок берётся из колоды, настройки — дефолтные. */
export function createQuizStage(deck: StageDeck): GameStage {
  return {
    id: crypto.randomUUID(),
    type: 'QUIZ',
    title: deck.title,
    deckId: deck.id,
    quiz: { seconds: 30, points: 500, speedBonus: 200, wrongPenalty: 0 },
  }
}

/** Этап «Своей игры» из колоды: категории добавляются автором позже, список пуст. */
export function createJeopardyStage(deck: StageDeck): GameStage {
  return {
    id: crypto.randomUUID(),
    type: 'JEOPARDY',
    title: deck.title,
    deckId: deck.id,
    jeopardy: { seconds: 30, wrongPenalty: null, selectionMode: 'HOST', voteCloseMode: 'ALL', categories: [] },
  }
}

/** Этап «Рынок прогнозов»: вопрос и исходы заполняет автор, ставки ограничены лимитами. */
export function createMarketStage(): GameStage {
  return {
    id: crypto.randomUUID(),
    type: 'MARKET',
    title: 'Рынок прогнозов',
    market: {
      question: '',
      outcomeA: 'Да',
      outcomeB: 'Нет',
      seconds: 60,
      minBet: 0,
      maxBet: 1000,
      allowChange: false,
      showPool: true,
      noWinners: 'NONE',
      noWinnersAmount: 0,
      noBets: 'NONE',
      noBetsAmount: 0,
      presetOutcome: null,
    },
  }
}

/**
 * Этап «Рулетка». weights: 37 ячеек (зеро + 36 номеров) с равным весом 1 — честный
 * шанс 1/37 на каждую; multipliers: 36 для зеро, 2 для номера — выплата при выигрыше.
 */
export function createRouletteStage(): GameStage {
  return {
    id: crypto.randomUUID(),
    type: 'ROULETTE',
    title: 'Рулетка',
    roulette: {
      seconds: 30,
      minBet: 1,
      maxBet: 1000,
      weights: Array<number>(37).fill(1),
      multipliers: [36, 2, 2, 2, 2],
    },
  }
}

export type CaseSector = NonNullable<NonNullable<GameStage['caseSettings']>['sectors']>[number]

/** Пустой сектор кейса для добавления автором. */
export function createCaseSector(): CaseSector {
  return {
    id: crypto.randomUUID(),
    title: '',
    weight: 10,
    kind: 'POINTS',
    amount: 100,
    minPercent: null,
    maxPercent: null,
  }
}

/**
 * Этап «Кейс» с шестью готовыми секторами (плюс, потеря, крупный выигрыш,
 * процентные риск/удача, нейтральный) — стартовая точка, которую автор правит под себя.
 */
export function createCaseStage(): GameStage {
  return {
    id: crypto.randomUUID(),
    type: 'CASE',
    title: 'Кейс',
    caseSettings: {
      launchMode: 'AUTO',
      sectors: [
        { id: crypto.randomUUID(), title: 'Небольшой плюс', weight: 30, kind: 'POINTS', amount: 500, minPercent: null, maxPercent: null },
        { id: crypto.randomUUID(), title: 'Потеря', weight: 20, kind: 'POINTS', amount: -300, minPercent: null, maxPercent: null },
        { id: crypto.randomUUID(), title: 'Крупный выигрыш', weight: 10, kind: 'POINTS', amount: 1000, minPercent: null, maxPercent: null },
        { id: crypto.randomUUID(), title: 'Удача в процентах', weight: 20, kind: 'PERCENT', amount: null, minPercent: 10, maxPercent: 30 },
        { id: crypto.randomUUID(), title: 'Риск в процентах', weight: 15, kind: 'PERCENT', amount: null, minPercent: -20, maxPercent: -5 },
        { id: crypto.randomUUID(), title: 'Без изменений', weight: 5, kind: 'POINTS', amount: 0, minPercent: null, maxPercent: null },
      ],
    },
  }
}

export type AuctionLot = NonNullable<NonNullable<GameStage['auction']>['lots']>[number]

/** Пустой лот аукциона для добавления автором. */
export function createAuctionLot(): AuctionLot {
  return {
    id: crypto.randomUUID(),
    title: '',
    description: '',
    reward: '',
    startPrice: 100,
    imageId: null,
  }
}

/** Этап «Аукцион» с настройками торгов по умолчанию; лоты добавляет автор. */
export function createAuctionStage(): GameStage {
  return {
    id: crypto.randomUUID(),
    type: 'AUCTION',
    title: 'Аукцион',
    auction: {
      seconds: 60,
      minimumStep: 10,
      extensionSeconds: 0,
      closeMode: 'TIMED',
      stepType: 'LINEAR',
      disputeMethod: 'HIGHEST_BID',
      noBidAction: 'SKIP',
      lots: [],
    },
  }
}

export type JeopardyCategory = NonNullable<NonNullable<GameStage['jeopardy']>['categories']>[number]

/**
 * Категория «Своей игры» из колоды и её карточек. Цены расставляются по порядку
 * (100, 200, …) с потолком 1 000 000, чтобы длинная колода не давала нереальных значений.
 */
export function createJeopardyCategory(deck: StageDeck, cards: readonly Card[]): JeopardyCategory {
  return {
    id: crypto.randomUUID(),
    title: deck.title,
    deckId: deck.id,
    prices: cards.map((card, index) => ({ cardId: card.id, points: Math.min((index + 1) * 100, 1000000) })),
  }
}
