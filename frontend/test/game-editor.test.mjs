import test from 'node:test'
import assert from 'node:assert/strict'
import { stageMeta } from '../app/utils/game-editor/stageMetadata.ts'
import {
  createAuctionLot, createAuctionStage, createCaseSector, createCaseStage,
  createJeopardyCategory, createJeopardyStage, createMarketStage, createQuizStage,
  createRouletteStage, defaultDynamicBalance,
} from '../app/utils/game-editor/stageFactories.ts'
import { stageDeckWarning, stageDisplayTitle, stageSubtitle, stageTypeCaption } from '../app/utils/game-editor/stagePresentation.ts'
import { moveItem, moveItemBy } from '../app/utils/game-editor/stageOrder.ts'
import { deepEqualJson, mergeSavePayload } from '../app/utils/game-editor/stageNormalization.ts'
import { LEGACY_EXTRA_FIELDS, LEGACY_INVALID_FORMAT, LEGACY_UNSUPPORTED_STAGE, legacyTransferBlock, legacyTransferPayload, validLegacyLocal, validStages } from '../app/utils/game-editor/legacyGame.ts'

test('stage metadata returns labels and safely describes unknown types', () => {
  assert.equal(stageMeta('QUIZ').label, 'Викторина')
  assert.equal(stageMeta('CASE').tone, 'terracotta')
  assert.deepEqual(stageMeta('NEW_MECHANIC'), {
    label: 'Неизвестный тип: NEW_MECHANIC',
    tone: 'neutral',
    hint: 'Этот тип этапа пока не поддерживается',
  })
})

test('stage factories preserve defaults and do not share mutable structures', () => {
  const deck = { id: 'deck-1', title: 'Коллекция' }
  assert.equal(createQuizStage(deck).deckId, 'deck-1')
  assert.deepEqual(createQuizStage(deck).quiz, { seconds: 30, points: 500, speedBonus: 200, wrongPenalty: 0 })
  assert.deepEqual(createJeopardyStage(deck).jeopardy, { seconds: 30, wrongPenalty: null, selectionMode: 'HOST', voteCloseMode: 'ALL', categories: [] })
  assert.equal(createMarketStage().market.noWinners, 'NONE')
  assert.equal(createMarketStage().market.maxBet, 1000)
  assert.deepEqual(createRouletteStage().roulette.weights, Array(37).fill(1))
  assert.deepEqual(createRouletteStage().roulette.multipliers, [36, 2, 2, 2, 2])
  assert.equal(createCaseStage().caseSettings.sectors.length, 6)
  assert.deepEqual(createAuctionStage().auction, {
    seconds: 60, minimumStep: 10, extensionSeconds: 0, closeMode: 'TIMED',
    stepType: 'LINEAR', disputeMethod: 'HIGHEST_BID', noBidAction: 'SKIP', lots: [],
  })

  const first = createQuizStage(deck)
  const second = createQuizStage(deck)
  assert.notEqual(first.id, second.id)
  first.quiz.points = 1
  assert.equal(second.quiz.points, 500)

  const caseA = createCaseStage().caseSettings.sectors
  const caseB = createCaseStage().caseSettings.sectors
  assert.notEqual(caseA[0].id, caseB[0].id)
  assert.notEqual(caseA[0], caseB[0])

  const balanceA = defaultDynamicBalance()
  const balanceB = defaultDynamicBalance()
  balanceA.leaderPenalties[0] = 99
  assert.equal(balanceB.leaderPenalties[0], 15)
  assert.notEqual(balanceA.leaderPenalties, balanceB.leaderPenalties)

  assert.equal(createCaseSector().amount, 100)
  assert.equal(createCaseSector().weight, 10)
  assert.equal(createAuctionLot().startPrice, 100)
  assert.equal(createAuctionLot().imageId, null)

  const category = createJeopardyCategory({ id: 'deck-2', title: 'Тема' }, Array.from({ length: 12 }, (_, i) => ({ id: `c${i}` })))
  assert.equal(category.prices[0].points, 100)
  assert.equal(category.prices.at(-1).points, 1200)
  assert.equal(category.title, 'Тема')
  const capped = createJeopardyCategory({ id: 'deck-3', title: 'Много' }, Array.from({ length: 10001 }, (_, i) => ({ id: `c${i}` })))
  assert.equal(capped.prices.at(-1).points, 1000000)
})

test('stage presentation keeps title, type, subtitle and availability distinctions', () => {
  const collection = new Map([['deck-1', { title: 'Моя коллекция' }]])
  const market = { id: 'm', type: 'MARKET', title: 'Запасной', market: { question: '  Вопрос?  ' } }
  const quiz = { id: 'q', type: 'QUIZ', title: 'Старое имя', deckId: 'deck-1' }
  const legacyQuiz = { id: 'q2', type: 'QUIZ', title: 'Старая', deckId: 'other' }

  assert.equal(stageDisplayTitle(market, collection), 'Вопрос?')
  assert.equal(stageDisplayTitle({ ...market, market: { question: '' } }, collection), 'Запасной')
  assert.equal(stageDisplayTitle(quiz, collection), 'Моя коллекция')
  assert.equal(stageTypeCaption({ ...market, market: { question: 'Рынок прогнозов' } }, collection), '')
  assert.equal(stageTypeCaption(quiz, collection), 'Викторина')
  assert.equal(stageSubtitle(quiz, collection), 'Коллекция: Моя коллекция')
  assert.equal(stageSubtitle(legacyQuiz, collection), 'Коллекция: Старая')
  assert.equal(stageSubtitle({ id: 'q3', type: 'QUIZ', title: 'Без' }, collection), 'Коллекция не выбрана')
  assert.equal(stageSubtitle(market, collection), 'Ставки на два исхода')
  assert.equal(stageDeckWarning(quiz, collection, {}), '')
  assert.equal(stageDeckWarning(market, collection, {}), '')
  assert.equal(stageDeckWarning(legacyQuiz, collection, { other: 'unavailable' }), 'Коллекция недоступна. Выберите другую или уберите этап.')
  assert.equal(stageDeckWarning(legacyQuiz, collection, { other: 'unknown' }), 'Не удалось проверить доступ к коллекции.')
  assert.equal(stageDeckWarning(legacyQuiz, collection, { other: 'checking' }), 'Коллекции нет в списке ваших коллекций или доступ не проверен.')
})

test('array order helpers return a new array and ignore invalid movement', () => {
  const source = ['a', 'b', 'c']
  const moved = moveItem(source, 0, 2)
  assert.deepEqual(moved, ['b', 'c', 'a'])
  assert.deepEqual(source, ['a', 'b', 'c'])
  assert.deepEqual(moveItemBy(source, 1, 1), ['a', 'c', 'b'])
  assert.deepEqual(moveItemBy(source, 0, -1), ['a', 'b', 'c'])
  assert.notEqual(moveItemBy(source, 0, -1), source)
  assert.deepEqual(moveItem(source, 5, 0), ['a', 'b', 'c'])
})

test('legacy draft validation and transfer payload preserve old rules', () => {
  const draft = {
    id: 'legacy-1', title: 'Старая игра', updatedAt: '2026-01-01',
    stages: [{ id: 's1', type: 'Викторина', title: 'Тема' }],
  }
  assert.equal(validLegacyLocal(undefined), true)
  assert.equal(validLegacyLocal(draft), true)
  assert.equal(validStages(draft.stages), true)
  assert.equal(validLegacyLocal({ ...draft, stages: [null] }), false)
  assert.equal(legacyTransferBlock(draft), null)

  const extraStage = { ...draft, stages: [{ ...draft.stages[0], question: 'unknown' }] }
  assert.equal(legacyTransferBlock(extraStage), 'extra')
  assert.equal(LEGACY_EXTRA_FIELDS, 'Перенос заблокирован: в черновике есть дополнительные данные, которые сервер пока не поддерживает.')
  assert.equal(legacyTransferBlock({ ...draft, stages: [{ ...draft.stages[0], type: 'CASE' }] }), 'stage')
  assert.equal(LEGACY_UNSUPPORTED_STAGE, 'Перенос заблокирован: в черновике есть нестандартный этап.')
  assert.equal(legacyTransferBlock({ ...draft, title: 42 }), 'format')
  assert.equal(LEGACY_INVALID_FORMAT, 'Перенос заблокирован: данные черновика имеют неверный формат. Данные сохранены в браузере.')

  const payload = legacyTransferPayload(draft)
  assert.deepEqual(payload.stages, [{ id: 's1', type: 'QUIZ', title: 'Тема', deckId: null }])
  assert.notEqual(payload.snapshot, draft)
  assert.equal(payload.snapshot.stages[0].type, 'Викторина')
})

test('deep equality and save payload merge handle stable keys and defaults', () => {
  assert.equal(deepEqualJson({ a: 1, b: undefined }, { a: 1 }), true)
  assert.equal(deepEqualJson({ a: 1, b: [2, 3] }, { b: [2, 3], a: 1 }), true)
  assert.equal(deepEqualJson({ a: 1 }, { a: 2 }), false)
  assert.equal(deepEqualJson([1, 2], [2, 1]), false)
  const base = { id: 'g', title: 'Старое', revision: 2, stages: [], initialBalance: 10, transition: { enabled: false, delay: 10 }, dynamicBalance: { enabled: false, leaderPenalties: [], trailingBonuses: [], reductionEnabled: false, leadThresholdPercent: null, reductionFaces: 1 } }
  assert.deepEqual(mergeSavePayload(base, { title: 'Новое' }), { title: 'Новое', stages: [], initialBalance: 10, transition: base.transition, dynamicBalance: base.dynamicBalance })
})
