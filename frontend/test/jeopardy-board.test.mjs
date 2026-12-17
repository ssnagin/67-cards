import test from 'node:test'
import assert from 'node:assert/strict'
import { boardRows, boardQuestion } from '../app/utils/content/jeopardy-board.mjs'

test('board aligns unequal prices and preserves questions with equal prices', () => {
  const a = { questions: [{ id: 'a', points: 200 }, { id: 'b', points: 100 }, { id: 'c', points: 100 }] }
  const b = { questions: [{ id: 'd', points: 200 }] }
  const rows = boardRows([a, b])
  assert.deepEqual(rows, [{ points: 100, index: 0 }, { points: 100, index: 1 }, { points: 200, index: 0 }])
  assert.equal(boardQuestion(a, rows[1]).id, 'c')
  assert.equal(boardQuestion(b, rows[0]), undefined)
  assert.equal(boardQuestion(b, rows[2]).id, 'd')
  assert.deepEqual(boardRows([]), [])
})
