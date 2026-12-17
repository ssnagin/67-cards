import test from 'node:test'
import assert from 'node:assert/strict'
import { caseReelItems, caseReelStrip, CASE_REEL_WINNER_INDEX } from '../app/utils/content/case-reel.mjs'

test('the marked item is the persisted result, and disabled sectors stay out of the reel', () => {
  const sectors = [
    { id: 'a', title: 'Плюс', weight: 1, kind: 'POINTS', amount: 100 },
    { id: 'disabled', title: 'Выключен', weight: 0, kind: 'POINTS', amount: -50 },
    { id: 'b', title: 'Минус', weight: 2, kind: 'PERCENT', minPercent: -10, maxPercent: -5 },
  ]
  const items = caseReelItems(sectors)
  assert.deepEqual(items.map(item => item.id), ['a', 'b'])
  assert.equal(items[1].spriteIndex, 2)
  assert.equal(items[0].effect, '+100 баллов')
  assert.equal(caseReelStrip(items, 'b')[CASE_REEL_WINNER_INDEX].id, 'b')
  assert.equal(caseReelStrip(items, 'a')[CASE_REEL_WINNER_INDEX].id, 'a')
  assert.deepEqual(caseReelStrip([], null), [])
})
