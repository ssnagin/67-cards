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

test('native deletion keeps answers as text without reassigning them', async () => {
  const { repairOutlineDeletion, ANSWER_MARK } = await import('../app/utils/content/outline.mjs')
  const original = `Первый\nВторой\n\t${ANSWER_MARK}Ответ второго`
  const promoted = repairOutlineDeletion(original, `Первый\n\t${ANSWER_MARK}Ответ второго`)
  assert.deepEqual(parseOutline(promoted).map(item => [item.front, item.back]), [['Первый', ''], ['Ответ второго', '']])
  const merged = repairOutlineDeletion(`Вопрос\n\t${ANSWER_MARK}Ответ`, `Вопрос\t${ANSWER_MARK}Ответ`)
  assert.deepEqual(parseOutline(merged).map(item => [item.front, item.back]), [['ВопросОтвет', '']])
  assert.equal(repairOutlineDeletion(original, ''), '')
})

test('deleting a question promotes its surviving answer without changing a neighbour', async () => {
  const { repairOutlineDeletion, ANSWER_MARK } = await import('../app/utils/content/outline.mjs')
  const before = `Первый\nВторой\n\t${ANSWER_MARK}Ответ`
  const after = `Первый\n\n\t${ANSWER_MARK}Ответ`
  const fixed = repairOutlineDeletion(before, after, { start: 7, end: 13 })
  assert.deepEqual(parseOutline(fixed).map(item => [item.front, item.back]), [['Первый', ''], ['Ответ', '']])
  const nested = `Первый\n\tВторой\n\t\t${ANSWER_MARK}Ответ`
  const nestedAfter = `Первый\n\t\t${ANSWER_MARK}Ответ`
  const nestedFixed = repairOutlineDeletion(nested, nestedAfter, { start: 7, end: 15 })
  assert.deepEqual(parseOutline(nestedFixed).map(item => [item.front, item.back]), [['Первый', ''], ['Ответ', '']])
})

test('replacing a question retains its answer', async () => {
  const { repairOutlineDeletion, ANSWER_MARK } = await import('../app/utils/content/outline.mjs')
  const before = `Первый\nВторой\n\t${ANSWER_MARK}Ответ`
  const after = `Первый\nНовый\n\t${ANSWER_MARK}Ответ`
  const fixed = repairOutlineDeletion(before, after, { start: 7, end: 13 })
  assert.deepEqual(parseOutline(fixed).map(item => [item.front, item.back]), [['Первый', ''], ['Новый', 'Ответ']])
})
