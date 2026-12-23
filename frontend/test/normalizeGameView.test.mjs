import assert from 'node:assert/strict'
import { test } from 'node:test'
import { normalizeGameView } from '../app/utils/normalizeGameView.ts'

const common = {
  status: 'RUNNING',
  scores: [],
  serverNow: '2026-12-22T12:00:00Z',
  availableBalance: null,
  leaderDraw: null,
}

test('завершённая сессия не сохраняет поля прошлого раунда', () => {
  const view = normalizeGameView({ ...common, status: 'FINISHED', round: null })
  assert.equal(view.roundId, null)
  assert.equal(view.phase, null)
  assert.deepEqual(view.options, [])
  assert.equal(view.image, null)
})

test('рынок сохраняет личные ставки и скрытый банк', () => {
  const view = normalizeGameView({
    ...common,
    availableBalance: 60,
    round: {
      id: 'round-1', phase: 'OPEN', type: 'MARKET', stageTitle: 'Прогноз',
      opensAt: null, deadline: null,
      stage: {
        question: 'Что произойдёт?', options: [], correctOption: null,
        betA: 40, betB: 0, betRevisionA: 1, betRevisionB: 0, pool: null,
        marketStats: null, marketVideoId: null, image: null,
      },
    },
  })
  assert.equal(view.roundId, 'round-1')
  assert.equal(view.betA, 40)
  assert.equal(view.betRevisionA, 1)
  assert.equal(view.pool, null)
  assert.equal(view.availableBalance, 60)
  assert.deepEqual(view.chosenOptions, [])
})

test('викторина не получает рыночные поля', () => {
  const view = normalizeGameView({
    ...common,
    round: {
      id: 'round-2', phase: 'RESULT', type: 'QUIZ', stageTitle: 'Вопрос',
      opensAt: null, deadline: null,
      stage: {
        question: [{ type: 'text', content: 'Вопрос' }], options: [],
        correctOption: 1, chosenOption: 1, correctOptions: [1],
        chosenOptions: [1], image: null,
      },
    },
  })
  assert.equal(view.correctOption, 1)
  assert.deepEqual(view.chosenOptions, [1])
  assert.equal(view.betA, 0)
  assert.equal(view.marketVideoId, null)
})
