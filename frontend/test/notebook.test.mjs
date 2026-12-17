import test from 'node:test'
import assert from 'node:assert/strict'
import { parseCardLine, sameCardLine } from '../app/utils/content/notebook.mjs'

test('typed arrows split question and answer, including nested cards', () => {
  assert.deepEqual(parseCardLine('\tВопрос->Ответ'), ['Вопрос', 'Ответ'])
  assert.deepEqual(parseCardLine('Вопрос -> Ответ -> ещё'), ['Вопрос', 'Ответ -> ещё'])
  assert.deepEqual(parseCardLine('Вопрос → Ответ'), ['Вопрос', 'Ответ'])
  assert.deepEqual(parseCardLine('A -> B → C'), ['A', 'B → C'])
  assert.deepEqual(parseCardLine('Вопрос'), ['Вопрос', ''])
  assert.deepEqual(parseCardLine('Вопрос ->'), ['Вопрос', ''])
})

test('typed and displayed separators identify the same card', () => {
  assert.equal(sameCardLine('Вопрос -> Ответ', 'Вопрос → Ответ'), true)
  assert.equal(sameCardLine('Вопрос -> Нет', 'Вопрос → Да'), false)
})
