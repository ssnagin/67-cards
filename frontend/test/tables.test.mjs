import test from 'node:test'
import assert from 'node:assert/strict'
import { setTable } from '../app/utils/content/tables.mjs'

test('adding and changing tables preserves all other blocks', () => {
  const text = { type: 'text', content: 'Вопрос' }
  const first = setTable([text], -1, [['A']])
  const second = setTable(first, -1, [['B']])
  const edited = setTable(second, 1, [['C']])
  assert.equal(edited.length, 3)
  assert.deepEqual(edited[0], text)
  assert.deepEqual(edited[1].data.rows, [['C']])
  assert.deepEqual(edited[2].data.rows, [['B']])
  assert.throws(() => setTable(edited, 0, [['X']]), /missing-table/)
})
