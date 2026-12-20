import test from 'node:test'
import assert from 'node:assert/strict'
import { createAuctionLot, createAuctionStage, createCaseSector, createCaseStage, createMarketStage, createQuizStage, createRouletteStage, defaultDynamicBalance, createJeopardyStage } from '../app/utils/game-editor/stageFactories.ts'
import { normalizeStageForSave } from '../app/utils/game-editor/stageNormalization.ts'
import { validateDynamicBalance, validateGeneralNumbers, GENERAL_NUMBERS_ERROR, DYNAMIC_BALANCE_ERROR } from '../app/utils/game-editor/gameValidation.ts'
import {
  validateAuctionSettings, validateCaseSettings, validateJeopardySettings, validateMarketSettings,
  validateQuizSettings, validateRouletteSettings, validateStageSettings,
  AUCTION_ERROR, CASE_ERROR, JEOPARDY_ERROR, MARKET_ERROR, QUIZ_ERROR, ROULETTE_ERROR,
} from '../app/utils/game-editor/validation/index.ts'

const deck = { id: 'd', title: 'Коллекция' }

test('quiz and market validators enforce numeric boundaries without mutating input', () => {
  const quiz = createQuizStage(deck).quiz
  assert.deepEqual(validateQuizSettings(quiz), { valid: true })
  assert.equal(validateQuizSettings({ ...quiz, seconds: 0 }).valid, false)
  assert.equal(validateQuizSettings({ ...quiz, seconds: 3601 }).valid, false)
  assert.equal(validateQuizSettings({ ...quiz, points: -1 }).valid, false)
  assert.equal(validateQuizSettings({ ...quiz, speedBonus: 1000001 }).valid, false)
  assert.equal(validateQuizSettings({ ...quiz, wrongPenalty: 1.5 }).issues[0].message, QUIZ_ERROR)

  const market = createMarketStage().market
  assert.deepEqual(validateMarketSettings(market), { valid: true })
  assert.equal(validateMarketSettings({ ...market, seconds: 3601 }).valid, false)
  assert.equal(validateMarketSettings({ ...market, minBet: -1 }).valid, false)
  assert.equal(validateMarketSettings({ ...market, maxBet: 1000001 }).valid, false)
  assert.equal(validateMarketSettings({ ...market, minBet: 100, maxBet: 10 }).issues[0].message, MARKET_ERROR)

  const raw = { ...createMarketStage(), market: { ...market, minBet: 500, maxBet: 10 } }
  const normalized = normalizeStageForSave(raw)
  assert.equal(normalized.market.maxBet, 500)
  assert.equal(raw.market.maxBet, 10)
  assert.notEqual(normalized.market, raw.market)
})

test('roulette validates weights, multipliers, precision and bets', () => {
  const roulette = createRouletteStage().roulette
  assert.deepEqual(validateRouletteSettings(roulette), { valid: true })
  assert.equal(validateRouletteSettings({ ...roulette, seconds: 0 }).valid, false)
  assert.equal(validateRouletteSettings({ ...roulette, minBet: 0 }).valid, false)
  assert.equal(validateRouletteSettings({ ...roulette, maxBet: 1000001 }).valid, false)
  assert.equal(validateRouletteSettings({ ...roulette, weights: Array(37).fill(0) }).valid, false)
  assert.equal(validateRouletteSettings({ ...roulette, weights: Array(36).fill(1) }).valid, false)
  assert.equal(validateRouletteSettings({ ...roulette, weights: [...Array(36).fill(1), -1] }).valid, false)
  assert.equal(validateRouletteSettings({ ...roulette, weights: [...Array(36).fill(1), 1000001] }).valid, false)
  assert.equal(validateRouletteSettings({ ...roulette, multipliers: [36, 2, 2, 2, 2.001] }).valid, false)
  assert.equal(validateRouletteSettings({ ...roulette, multipliers: [36, 2, 2, 2] }).valid, false)
  assert.equal(validateRouletteSettings({ ...roulette, multipliers: [36, 2, 2, 2, 1001] }).issues[0].message, ROULETTE_ERROR)
  const normalized = normalizeStageForSave({ ...createRouletteStage(), roulette: { ...roulette, minBet: 500, maxBet: 100 } })
  assert.equal(normalized.roulette.maxBet, 500)
})

test('case validates launch mode, sector effects and positive weight', () => {
  const settings = createCaseStage().caseSettings
  assert.deepEqual(validateCaseSettings(settings), { valid: true })
  assert.equal(validateCaseSettings({ ...settings, launchMode: 'OTHER' }).valid, false)
  assert.equal(validateCaseSettings({ ...settings, sectors: [] }).valid, false)
  const sector = createCaseSector()
  assert.equal(validateCaseSettings({ ...settings, sectors: [{ ...sector, title: '  ' }] }).valid, false)
  assert.equal(validateCaseSettings({ ...settings, sectors: [{ ...sector, title: 'x'.repeat(201) }] }).valid, false)
  assert.equal(validateCaseSettings({ ...settings, sectors: [{ ...sector, weight: -1 }] }).valid, false)
  assert.equal(validateCaseSettings({ ...settings, sectors: [{ ...sector, weight: 0 }] }).valid, false)
  assert.equal(validateCaseSettings({ ...settings, sectors: [{ ...sector, amount: 1000000001 }] }).valid, false)
  assert.equal(validateCaseSettings({ ...settings, sectors: [{ ...sector, kind: 'PERCENT', amount: null, minPercent: 50, maxPercent: 10 }] }).valid, false)
  assert.equal(validateCaseSettings({ ...settings, sectors: [{ ...sector, kind: 'UNKNOWN' }] }).valid, false)
  assert.equal(validateCaseSettings({ ...settings, sectors: [{ ...sector, title: 'ok', kind: 'PERCENT', amount: null, minPercent: -100, maxPercent: 1000, weight: 1 }] }).valid, true)
  assert.equal(validateCaseSettings({ ...settings, sectors: [{ ...sector, title: 'ok', amount: 1000000001, weight: 1 }] }).issues[0].message, CASE_ERROR)
})

test('auction and jeopardy validators preserve limits and penalty semantics', () => {
  const auction = createAuctionStage().auction
  assert.deepEqual(validateAuctionSettings(auction), { valid: true })
  assert.equal(validateAuctionSettings({ ...auction, seconds: 0 }).valid, false)
  assert.equal(validateAuctionSettings({ ...auction, minimumStep: 0 }).valid, false)
  assert.equal(validateAuctionSettings({ ...auction, extensionSeconds: 3601 }).valid, false)
  assert.equal(validateAuctionSettings({ ...auction, lots: [{ ...createAuctionLot(), startPrice: -1 }] }).valid, false)
  assert.equal(validateAuctionSettings({ ...auction, lots: [{ ...createAuctionLot(), startPrice: 1000000001 }] }).valid, false)
  assert.equal(validateAuctionSettings({ ...auction, lots: [{ ...createAuctionLot(), startPrice: 0 }] }).valid, true)
  assert.equal(validateAuctionSettings({ ...auction, seconds: 0 }).issues[0].message, AUCTION_ERROR)

  const jeopardy = createJeopardyStage(deck).jeopardy
  assert.deepEqual(validateJeopardySettings(jeopardy), { valid: true })
  assert.equal(validateJeopardySettings({ ...jeopardy, seconds: 3601 }).valid, false)
  assert.equal(validateJeopardySettings({ ...jeopardy, wrongPenalty: 0 }).valid, true)
  assert.equal(validateJeopardySettings({ ...jeopardy, wrongPenalty: -1 }).valid, false)
  assert.equal(validateJeopardySettings({ ...jeopardy, manualBonusPercent: 99 }).valid, false)
  assert.equal(validateJeopardySettings({ ...jeopardy, manualBonusPercent: 1000 }).valid, true)
  assert.equal(validateJeopardySettings({ ...jeopardy, manualBonusPercent: 1001 }).issues[0].message, JEOPARDY_ERROR)
})

test('aggregate validation and general settings return exact messages', () => {
  const stage = createQuizStage(deck)
  assert.deepEqual(validateStageSettings(stage), [])
  assert.equal(validateStageSettings({ ...stage, quiz: { ...stage.quiz, seconds: 0 } })[0].message, QUIZ_ERROR)
  const both = { ...createRouletteStage(), quiz: createQuizStage(deck).quiz }
  assert.equal(validateStageSettings({ ...both, roulette: { ...both.roulette, seconds: 0 }, quiz: { ...both.quiz, seconds: 0 } })[0].message, ROULETTE_ERROR)

  assert.deepEqual(validateGeneralNumbers(0, 3), { valid: true })
  assert.deepEqual(validateGeneralNumbers(1000000, 120), { valid: true })
  assert.equal(validateGeneralNumbers(-1, 3).issues[0].message, GENERAL_NUMBERS_ERROR)
  assert.equal(validateGeneralNumbers(0, 2).valid, false)
  assert.equal(validateGeneralNumbers(1000001, 120).valid, false)
  assert.equal(validateGeneralNumbers(0, 121).valid, false)

  const balance = defaultDynamicBalance()
  assert.deepEqual(validateDynamicBalance(balance), { valid: true })
  assert.equal(validateDynamicBalance({ ...balance, leaderPenalties: [101] }).valid, false)
  assert.equal(validateDynamicBalance({ ...balance, trailingBonuses: [-1] }).valid, false)
  assert.equal(validateDynamicBalance({ ...balance, reductionFaces: 0 }).valid, false)
  assert.equal(validateDynamicBalance({ ...balance, reductionFaces: 7 }).valid, false)
  assert.equal(validateDynamicBalance({ ...balance, reductionEnabled: true, leadThresholdPercent: null }).valid, false)
  assert.equal(validateDynamicBalance({ ...balance, reductionEnabled: true, leadThresholdPercent: 1000000000 }).valid, true)
  assert.equal(validateDynamicBalance({ ...balance, reductionEnabled: true, leadThresholdPercent: -1 }).issues[0].message, DYNAMIC_BALANCE_ERROR)
})
