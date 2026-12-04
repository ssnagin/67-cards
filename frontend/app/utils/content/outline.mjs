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

// Repair invisible structure after native deletion, keeping the visible text intact.
export function repairOutlineDeletion(before, after, selection) {
  if (!before || !after || before === after) return after
  let start = 0
  while (start < before.length && start < after.length && before[start] === after[start]) start++
  let oldEnd = before.length
  let newEnd = after.length
  while (oldEnd > start && newEnd > start && before[oldEnd - 1] === after[newEnd - 1]) { oldEnd--; newEnd-- }
  if (oldEnd === start) return after
  if (selection && selection.end > selection.start && selection.start <= start && selection.end >= oldEnd) {
    start = selection.start
    newEnd = start + Math.max(0, after.length - (before.length - (selection.end - selection.start)))
    oldEnd = selection.end
  }
  const oldLines = before.split('\n')
  let oldEntries
  try { oldEntries = parseOutline(before) } catch { oldEntries = [] }
  let fixed = after
  for (const entry of [...oldEntries].reverse()) {
    if (entry.answerLine === undefined) continue
    const questionStart = oldLines.slice(0, entry.line).reduce((sum, line) => sum + line.length + 1, 0)
    const answerStart = oldLines.slice(0, entry.answerLine).reduce((sum, line) => sum + line.length + 1, 0)
    const marker = answerStart + oldLines[entry.answerLine].indexOf(ANSWER_MARK)
    // Removing a whole question but leaving its answer promotes the answer to a card.
    const contentStart = questionStart + (oldLines[entry.line].match(/^\t*/)?.[0].length ?? 0)
    const questionEnd = answerStart - 1
    if (start <= contentStart && oldEnd >= questionEnd && oldEnd <= marker && !after.slice(start, newEnd).trim()) {
      const position = marker - (oldEnd - start) + (newEnd - start)
      if (fixed[position] === ANSWER_MARK) {
        const tab = position > 0 && fixed[position - 1] === '\t' ? 1 : 0
        fixed = fixed.slice(0, position - tab) + fixed.slice(position + 1)
      }
    }
  }
  // A deleted line break merges the visible texts, not the hidden separator.
  return fixed.split('\n').map(line => {
    const marker = line.indexOf(ANSWER_MARK)
    if (marker < 0 || /^\t*$/.test(line.slice(0, marker))) return line
    return line.slice(0, marker).replace(/\t+$/, '') + line.slice(marker + 1)
  }).join('\n')
}
