import { parseCardLine } from './notebook.mjs'

// Invisible separator distinguishes an answer from an independent nested card.
export const ANSWER_MARK = '\u2063'
export function parseOutline(value) {
  const result = []
  for (const [index, line] of value.split('\n').entries()) {
    if (!line.trim()) continue
    const depth = line.match(/^\t*/)[0].length
    const body = line.slice(depth)
    if (body.startsWith(ANSWER_MARK) || body.startsWith('↳ ')) {
      const previous = result[result.length - 1]
      if (!previous || depth !== previous.depth + 1 || previous.answerLine !== undefined) throw new Error('invalid-answer')
      const answer = body.slice(body.startsWith(ANSWER_MARK) ? ANSWER_MARK.length : 2)
      if (previous.back && previous.back !== answer) throw new Error('conflicting-answer')
      previous.back = answer
      previous.answerLine = index
      continue
    }
    if (body.includes(ANSWER_MARK)) throw new Error('invalid-answer')
    const [front, back] = parseCardLine(body)
    if (!front.trim() && back.trim()) throw new Error('empty-question')
    result.push({ front, back, depth, line: index })
  }
  return result
}
export function outlineCard(card, front, back) {
  const indent = '\t'.repeat(Math.min(64, Math.max(0, card.depth ?? 0)))
  return indent + front + (back ? `\n${indent}\t${ANSWER_MARK}${back}` : '')
}
export function cardKey(front, back) { return JSON.stringify([front, back]) }
