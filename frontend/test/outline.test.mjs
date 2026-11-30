import test from 'node:test'
import assert from 'node:assert/strict'
import { parseOutline, outlineCard } from '../app/utils/content/outline.mjs'

test('answers stay on the parent while nested points remain cards', () => {
  const text = outlineCard({ depth: 0 }, 'Вопрос', 'Ответ') + '\n\tДочерняя карточка'
  assert.deepEqual(parseOutline(text), [
    { front: 'Вопрос', back: 'Ответ', depth: 0, line: 0, answerLine: 1 },
    { front: 'Дочерняя карточка', back: '', depth: 1, line: 2 },
  ])
})

test('a misplaced answer cannot overwrite a different card', () => {
  assert.throws(() => parseOutline('↳ Ответ'), /invalid-answer/)
  assert.throws(() => parseOutline('Вопрос\n\t\t↳ Ответ'), /invalid-answer/)
})

test('ambiguous or questionless answers are rejected', () => {
  assert.throws(() => parseOutline('Вопрос -> Ответ\n\t↳ '), /conflicting-answer/)
  assert.throws(() => parseOutline('->Ответ'), /empty-question/)
})

test('a merged invisible answer marker is rejected', () => {
  assert.throws(() => parseOutline('Вопрос\u2063Ответ'), /invalid-answer/)
})
