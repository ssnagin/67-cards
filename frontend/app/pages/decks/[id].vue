<script setup lang="ts">
import EditorChrome from '~/components/content/EditorChrome.vue'
import InlineDocument from '~/components/content/InlineDocument.vue'
import DeckTitleEditor from '~/components/content/DeckTitleEditor.vue'
import DeckTraining from '~/components/content/DeckTraining.vue'
import CardTableEditor from '~/components/content/CardTableEditor.vue'
import { useApi } from '~/composables/api/useApi'
import { useCards } from '~/composables/content/useCards'
import { apiEndpoints } from '~/utils/apiEndpoints'
import { parseCardLine } from '~/utils/content/notebook.mjs'
import { parseOutline, outlineCard, cardKey, ANSWER_MARK, repairOutlineDeletion } from '~/utils/content/outline.mjs'
import { setTable } from '~/utils/content/tables.mjs'
import type { Card, CardSide } from '~/types/content/card'
import type { Deck } from '~/types/content/deck'

const route = useRoute()
const deckId = route.params.id as string
const api = useApi()
const { cards, list, create, update, remove } = useCards(deckId)
const deck = ref<Deck | null>(null)
const canEdit = ref(false)
const text = ref('')
const loaded = ref(false)
const saving = ref(false)
const failure = ref('')
const help = ref(false)
const training = ref(false)
const documentView = ref(false)
const titleStatus = ref<'saved' | 'saving' | 'error' | 'dirty'>('saved')
const trainingCards = ref<Card[]>([])
const editor = ref<HTMLTextAreaElement | null>(null)
const cursorLine = ref(0)
const tableCard = ref<Card | null>(null)
const tableSide = ref<'front' | 'back'>('front')
const tableBlockIndex = ref(-1)
const tableRows = ref<string[][]>([['', ''], ['', '']])
const tableBusy = ref(false)
const tableError = ref('')
const actionError = ref('')
const toast = ref('')
const pendingClear = ref(false)
let toastTimer: ReturnType<typeof setTimeout> | undefined
function showToast(message: string) {
  if (!message) return
  toast.value = message
  clearTimeout(toastTimer)
  toastTimer = setTimeout(() => { toast.value = '' }, 5000)
}
watch(failure, showToast)
watch(actionError, showToast)
watch(tableError, showToast)
const titleEditor = ref<{ retry: () => void } | null>(null)

let timer: ReturnType<typeof setTimeout> | undefined
let beforeInput: string | null = null
let beforeSelection: { start: number; end: number } | undefined
let savedText = ''
const persisted = shallowRef<Card[]>([])
const sideText = (side?: CardSide) => side?.blocks?.find(block => block?.type === 'text')?.content ?? ''
const lineOf = (card: Card) => outlineCard(card, sideText(card.front), sideText(card.back))
const depthOf = (line: string) => line.match(/^\t*/)?.[0].length ?? 0
const mirrorLines = computed(() => text.value.split('\n'))
const scrollTop = ref(0)
const tabWidth = ref(18)
function measureIndent() {
  const element = editor.value
  if (!element) return
  const style = getComputedStyle(element)
  const context = document.createElement('canvas').getContext('2d')
  if (!context) return
  context.font = `${style.fontStyle} ${style.fontWeight} ${style.fontSize} ${style.fontFamily}`
  tabWidth.value = context.measureText(' ').width * 4
}
// A plain-text view cannot safely represent other blocks or embedded line breaks.
const unsupported = computed(() => persisted.value.some(card => [card.front, card.back].some(side => {
  const blocks = side?.blocks ?? []
  return blocks.filter(block => block?.type === 'text').length > 1 || blocks.some(block => !block || (block.type !== 'text' && block.type !== 'table') || (block.type === 'text' && /[\r\n]/.test(block.content ?? '')))
}) || (!sideText(card.front).trim() && !!sideText(card.back).trim()) || ((!sideText(card.front).trim() && !sideText(card.back).trim()) && [card.front, card.back].some(side => (side?.blocks ?? []).some(block => block?.type === 'table'))) || ((card.back?.blocks ?? []).some(block => block && (block.type !== 'text' || Boolean(block.content))) && /->|→/.test(sideText(card.front))) || sideText(card.front).startsWith('↳ ') || sideText(card.front).startsWith(ANSWER_MARK) || sideText(card.front).startsWith('\t') || (card.depth ?? 0) < 0 || (card.depth ?? 0) > 64))
const status = computed(() => failure.value || tableError.value || titleStatus.value === 'error' ? 'Не удалось сохранить' : saving.value || tableBusy.value || titleStatus.value !== 'saved' || text.value !== savedText ? 'Сохраняем…' : tableCard.value ? 'Изменения таблицы не сохранены' : 'Сохранено')
function sideWithText(side: CardSide | undefined, value: string): CardSide {
  const blocks = [...(side?.blocks ?? [])]
  const i = blocks.findIndex(block => block?.type === 'text')
  if (i < 0) { if (value) blocks.push({ type: 'text', content: value }) }
  else blocks[i] = { ...blocks[i]!, content: value }
  return { ...side, blocks }
}
function schedule() {
  pendingClear.value = false
  failure.value = ''
  clearTimeout(timer)
  timer = setTimeout(() => void save(), 900)
}
async function save() {
  clearTimeout(timer)
  if (!loaded.value || !canEdit.value || saving.value || unsupported.value || text.value === savedText) return
  saving.value = true
  failure.value = ''
  const sent = text.value
  let lines
  try { lines = parseOutline(sent) } catch (cause) {
    failure.value = cause instanceof Error && cause.message === 'empty-question' ? 'Добавьте текст вопроса перед ответом.' : cause instanceof Error && cause.message === 'conflicting-answer' ? 'У карточки указано два разных ответа. Оставьте один.' : 'Ответ должен находиться непосредственно под вопросом.'
    saving.value = false
    return
  }
  if (lines.some((line, index) => line.depth > 64 || line.depth > (index ? lines[index - 1]!.depth + 1 : 0))) {
    failure.value = 'У вложенной карточки должен быть родитель. Исправьте отступ.'
    saving.value = false
    return
  }
  // Match unchanged lines first so pasting or deleting lines does not shift card identities.
  const available = [...persisted.value].sort((a, b) => (a.position ?? Number.MAX_SAFE_INTEGER) - (b.position ?? Number.MAX_SAFE_INTEGER))
  // Do not guess which duplicate owns an attached table when its position changes.
  const keyFor = (card: Card) => cardKey(sideText(card.front), sideText(card.back))
  const risky = available.some((card, index) => {
    const key = keyFor(card)
    const duplicate = available.filter(item => keyFor(item) === key).length > 1
    const hasTable = [card.front, card.back].some(side => (side?.blocks ?? []).some(block => block?.type === 'table'))
    const originalCount = available.filter(item => keyFor(item) === key).length
    const newCount = lines.filter(item => cardKey(item.front, item.back) === key).length
    return duplicate && hasTable && (originalCount !== newCount || !lines[index] || cardKey(lines[index]!.front, lines[index]!.back) !== key || lines[index]!.depth !== (card.depth ?? 0))
  })
  if (risky && lines.length !== 0) {
    failure.value = 'Нельзя однозначно сопоставить одинаковые карточки с таблицами. Измените их по отдельности.'
    saving.value = false
    return
  }
  const matched: (Card | undefined)[] = Array(lines.length).fill(undefined)
  // Preserve identity by position when only indentation changed, even for duplicate text.
  if (available.length === lines.length) {
    for (let i = 0; i < lines.length; i++) {
      const card = available.find(item => item.position === i)
      if (card && cardKey(sideText(card.front), sideText(card.back)) === cardKey(lines[i]!.front, lines[i]!.back)) {
        matched[i] = card
        available.splice(available.indexOf(card), 1)
      }
    }
  }
  lines.forEach((line, i) => {
    if (matched[i]) return
    const index = available.findIndex(card => (card.depth ?? 0) === line.depth && cardKey(sideText(card.front), sideText(card.back)) === cardKey(line.front, line.back))
    if (index >= 0) matched[i] = available.splice(index, 1)[0]
  })
  // Indentation is structural: moving a subtree must retain card identities.
  for (let i = 0; i < lines.length; i++) {
    if (matched[i]) continue
    const index = available.findIndex(card => cardKey(sideText(card.front), sideText(card.back)) === cardKey(lines[i]!.front, lines[i]!.back))
    if (index >= 0) matched[i] = available.splice(index, 1)[0]
  }
  const changedCount = matched.filter(item => !item).length
  const unmatchedTables = available.some(card => [card.front, card.back].some(side => (side?.blocks ?? []).some(block => block?.type === 'table')))
  if (unmatchedTables && available.length && changedCount && (available.length !== changedCount || changedCount > 1)) {
    failure.value = 'Не удалось однозначно сопоставить изменённые строки. Отмените изменение и внесите его по частям.'
    saving.value = false
    return
  }
  for (let i = 0; i < matched.length; i++) if (!matched[i] && available.length) matched[i] = available.shift()
  try {
    for (let i = 0; i < lines.length; i++) {
      const old = matched[i]
      const unchanged = old && cardKey(sideText(old.front), sideText(old.back)) === cardKey(lines[i]!.front, lines[i]!.back)
      const backHasContent = (old?.back?.blocks ?? []).some(block => block && (block.type !== 'text' || Boolean(block.content)))
      if (old && backHasContent && /->|→/.test(sideText(old.front)) && !unchanged) {
        throw new Error('ambiguous saved question')
      }
      const { front, back } = lines[i]!
      const card: Card = { ...(old ?? { id: '', deckId, front: { blocks: [] }, back: { blocks: [] } }), position: i, depth: lines[i]!.depth, front: sideWithText(old?.front, front), back: sideWithText(old?.back, back) }
      if (!old) {
        const created = await create(card) as Card
        persisted.value = [...persisted.value, created]
      } else if (!unchanged || (!(old.back?.blocks ?? []).some(block => block && (block.type !== 'text' || Boolean(block.content))) && /->|→/.test(sideText(old.front)) && parseCardLine(sideText(old.front)).every(part => part.trim())) || old.position !== i || (old.depth ?? 0) !== lines[i]!.depth) {
        const changed = await update(old.id, card) as Card
        persisted.value = persisted.value.map(item => item.id === old.id ? changed : item)
      }
    }
    for (const old of available) {
      await removeExisting(old.id)
      persisted.value = persisted.value.filter(card => card.id !== old.id)
    }
    savedText = sent
    if (!lines.length) documentView.value = false
  } catch (cause) {
    // Requests before the failure may already have changed the server snapshot.
    savedText = [...persisted.value].sort((a, b) => (a.position ?? Number.MAX_SAFE_INTEGER) - (b.position ?? Number.MAX_SAFE_INTEGER)).map(lineOf).join('\n')
    failure.value = cause instanceof Error && cause.message === 'ambiguous saved question'
      ? 'В сохранённом вопросе есть стрелка. Изменение этой карточки пока недоступно.'
      : 'Изменения не сохранены. Проверьте соединение и повторите попытку.'
  } finally {
    saving.value = false
    if (!failure.value && text.value !== savedText) schedule()
    else if (!failure.value && !tableCard.value && document.activeElement !== editor.value && persisted.value.some(card => [card.front, card.back].some(side => (side?.blocks ?? []).some(block => block?.type === 'table')))) documentView.value = true
  }
}
// A missing card already satisfies deletion after a lost response.
async function removeExisting(id: string) {
  try { await remove(id) } catch (cause) {
    const error = cause as { statusCode?: number; response?: { status?: number } }
    if (error.statusCode !== 404 && error.response?.status !== 404) throw cause
  }
}
async function clearDocument() {
  if (!canEdit.value || saving.value || tableCard.value) return
  clearTimeout(timer)
  pendingClear.value = true
  saving.value = true
  failure.value = ''
  try {
    for (const card of [...persisted.value]) {
      await removeExisting(card.id)
      persisted.value = persisted.value.filter(item => item.id !== card.id)
    }
    text.value = ''
    savedText = ''
    documentView.value = false
    pendingClear.value = false
    await nextTick()
    editor.value?.focus()
    resizeEditor()
  } catch {
    // Confirmed deletions stay reflected locally; retry continues with remaining ids.
    text.value = [...persisted.value].sort((a, b) => (a.position ?? Number.MAX_SAFE_INTEGER) - (b.position ?? Number.MAX_SAFE_INTEGER)).map(lineOf).join('\n')
    savedText = text.value
    failure.value = 'Не удалось удалить все карточки. Повторите попытку.'
  } finally { saving.value = false }
}
function retryFailure() {
  if (titleStatus.value === 'error') { titleEditor.value?.retry(); return }
  if (tableError.value && tableCard.value) { void saveTable(); return }
  if (pendingClear.value) void clearDocument()
  else void save()
}
async function openTraining() {
  if (saving.value || tableCard.value || titleStatus.value !== 'saved') return
  if (canEdit.value && !unsupported.value && text.value !== savedText) await save()
  if (failure.value || titleStatus.value !== 'saved' || tableCard.value || (!unsupported.value && text.value !== savedText)) return
  // Training uses a stable, server-confirmed snapshot, including older typed arrows.
  trainingCards.value = [...persisted.value]
    .sort((a, b) => (a.position ?? Number.MAX_SAFE_INTEGER) - (b.position ?? Number.MAX_SAFE_INTEGER))
    .map(card => {
      const front = sideText(card.front)
      if ((card.back?.blocks ?? []).some(block => block && (block.type !== 'text' || Boolean(block.content))) || !/(?:->|→)/.test(front)) return card
      const [question, answer] = parseCardLine(front)
      if (!question || !answer) return card
      return { ...card, front: sideWithText(card.front, question), back: sideWithText(card.back, answer) }
    })
  training.value = true
}
async function editorBlur() {
  await save()
  if (!failure.value && text.value === savedText && persisted.value.some(card => [card.front, card.back].some(side => (side?.blocks ?? []).some(block => block?.type === 'table')))) {
    if (document.activeElement !== editor.value && !tableCard.value) documentView.value = true
  }
}
function captureBeforeInput(event: Event) {
  const element = event.target as HTMLTextAreaElement
  beforeInput = element.value
  beforeSelection = { start: element.selectionStart, end: element.selectionEnd }
}
function handleEditorInput(event: Event) {
  const element = event.target as HTMLTextAreaElement
  const caret = element.selectionStart
  const repaired = beforeInput === null ? element.value : repairOutlineDeletion(beforeInput, element.value, beforeSelection)
  beforeInput = null
  beforeSelection = undefined
  if (repaired !== element.value) {
    const offset = element.value.length - repaired.length
    element.value = repaired
    element.setSelectionRange(Math.max(0, caret - offset), Math.max(0, caret - offset))
  }
  text.value = repaired
  schedule(); rememberCursor(); resizeEditor()
}
function rememberCursor() {
  const element = editor.value
  if (element) cursorLine.value = element.value.slice(0, element.selectionStart).split('\n').length - 1
}
function selectedEntry() {
  const entries = parseOutline(text.value)
  return entries.findIndex(entry => entry.line === cursorLine.value || entry.answerLine === cursorLine.value)
}
function addAnswer() {
  if (documentView.value) { actionError.value = 'Выберите карточку для редактирования.'; return }
  if (!editor.value || !canEdit.value || unsupported.value || tableCard.value) return
  actionError.value = ''
  rememberCursor()
  try {
    const entries = parseOutline(text.value)
    const entry = entries[selectedEntry()]
    if (!entry) return
    const lines = text.value.split('\n')
    if (entry.answerLine !== undefined) {
      const offset = lines.slice(0, entry.answerLine).reduce((sum, line) => sum + line.length + 1, 0) + lines[entry.answerLine]!.length
      editor.value.focus(); editor.value.setSelectionRange(offset, offset)
      return
    }
    const offset = lines.slice(0, entry.line).reduce((sum, line) => sum + line.length + 1, 0)
    const lineEnd = offset + lines[entry.line]!.length
    editor.value.focus()
    if (entry.back) {
      editor.value.setSelectionRange(offset, lineEnd)
      document.execCommand('insertText', false, `${'\t'.repeat(entry.depth)}${entry.front}\n${'\t'.repeat(entry.depth + 1)}${ANSWER_MARK}${entry.back}`)
    } else {
      editor.value.setSelectionRange(lineEnd, lineEnd)
      document.execCommand('insertText', false, `\n${'\t'.repeat(entry.depth + 1)}${ANSWER_MARK}`)
    }
    text.value = editor.value.value
    rememberCursor(); schedule()
  } catch { actionError.value = 'Исправьте положение строки ответа.' }
}
const selectedCard = computed(() => {
  if (text.value !== savedText || saving.value) return null
  try {
    const index = selectedEntry()
    return index < 0 ? null : [...persisted.value].sort((a, b) => (a.position ?? Number.MAX_SAFE_INTEGER) - (b.position ?? Number.MAX_SAFE_INTEGER))[index] ?? null
  } catch { return null }
})
function visibleTables(side: 'front' | 'back') {
  return (selectedCard.value?.[side]?.blocks ?? []).flatMap((block, index) => {
    if (block?.type !== 'table') return []
    const data = block.data as { rows?: unknown } | undefined
    if (!data || !Array.isArray(data.rows) || !data.rows.every(row => Array.isArray(row) && row.every(cell => typeof cell === 'string'))) return []
    return [{ index, rows: data.rows as string[][] }]
  })
}
async function openTable(side: 'front' | 'back', blockIndex = -1) {
  if (saving.value || !canEdit.value || unsupported.value || tableCard.value) return
  if (documentView.value) { actionError.value = 'Выберите карточку для редактирования.'; return }
  if (blockIndex >= 0 && text.value !== savedText) return
  actionError.value = ''
  let index: number
  try { index = selectedEntry() } catch { actionError.value = 'Исправьте положение строки ответа.'; return }
  if (index < 0) { actionError.value = 'Выберите вопрос или ответ, чтобы добавить таблицу.'; return }
  if (text.value !== savedText) await save()
  if (failure.value || text.value !== savedText) return
  const card = [...persisted.value].sort((a, b) => (a.position ?? Number.MAX_SAFE_INTEGER) - (b.position ?? Number.MAX_SAFE_INTEGER))[index]
  if (!card) return
  const block = blockIndex >= 0 ? card[side]?.blocks?.[blockIndex] : undefined
  if (blockIndex >= 0 && block?.type !== 'table') { actionError.value = 'Таблица изменилась. Выберите её снова.'; return }
  const data = block?.data as { rows?: unknown } | undefined
  if (block && (!data || !Array.isArray(data.rows) || !data.rows.length || !data.rows.every(row => Array.isArray(row) && row.length && row.every(cell => typeof cell === 'string')))) {
    actionError.value = 'Формат существующей таблицы не поддерживается; данные сохранены.'; return
  }
  tableRows.value = data?.rows ? (data.rows as string[][]).map(row => [...row]) : [['', ''], ['', '']]
  tableBlockIndex.value = blockIndex
  tableSide.value = side
  tableCard.value = card
  tableError.value = ''
}
async function saveTable() {
  if (!tableCard.value || tableBusy.value) return
  tableBusy.value = true; tableError.value = ''
  const card = tableCard.value
  const side = card[tableSide.value] ?? { blocks: [] }
  const blocks = setTable(side.blocks ?? [], tableBlockIndex.value, tableRows.value)
  let payload: Card = { ...card, [tableSide.value]: { ...side, blocks } }
  // Older cards may still have both sides in the question as `question -> answer`.
  const backHasContent = (card.back?.blocks ?? []).some(block => block && (block.type !== 'text' || Boolean(block.content)))
  if (!backHasContent && /->|→/.test(sideText(card.front))) {
    const [question, answer] = parseCardLine(sideText(card.front))
    if (question?.trim() && answer?.trim()) {
      payload = { ...payload, front: sideWithText(payload.front, question), back: sideWithText(payload.back, answer) }
    }
  }
  try {
    const result = await update(card.id, payload) as Card
    persisted.value = persisted.value.map(item => item.id === card.id ? result : item)
    if (text.value === savedText && lineOf(card) !== lineOf(result)) {
      text.value = [...persisted.value].sort((a, b) => (a.position ?? Number.MAX_SAFE_INTEGER) - (b.position ?? Number.MAX_SAFE_INTEGER)).map(lineOf).join('\n')
      savedText = text.value
    }
    tableCard.value = null
    documentView.value = true
  } catch { tableError.value = 'Не удалось сохранить таблицу. Повторите попытку.' }
  finally { tableBusy.value = false }
}
function indent(event: KeyboardEvent) {
  if (event.key === 'Escape') { editor.value?.blur(); return }
  if (!editor.value || unsupported.value || !canEdit.value || event.isComposing) return
  const element = editor.value
  const start = element.selectionStart
  const end = element.selectionEnd
  const from = start === 0 ? 0 : element.value.lastIndexOf('\n', start - 1) + 1
  let to = element.value.indexOf('\n', end)
  if (to < 0) to = element.value.length
  const currentLine = element.value.slice(from, to)
  const answerLine = currentLine.replace(/^\t*/, '').startsWith(ANSWER_MARK) || currentLine.replace(/^\t*/, '').startsWith('↳ ')
  const level = Math.max(0, depthOf(currentLine) - (answerLine ? 1 : 0))
  if (answerLine && event.key === 'Tab') { event.preventDefault(); return }
  if (event.key === 'Enter' && !event.shiftKey && !event.ctrlKey && !event.metaKey && !event.altKey) {
    event.preventDefault()
    // A sibling goes after the current subtree, so children keep their parent.
    if (start === end && start === to) {
      let cursor = to
      while (cursor < element.value.length) {
        const nextEnd = element.value.indexOf('\n', cursor + 1)
        const finish = nextEnd < 0 ? element.value.length : nextEnd
        const line = element.value.slice(cursor + 1, finish)
        if (line.trim() && depthOf(line) <= level) break
        cursor = finish
      }
      element.setSelectionRange(cursor, cursor)
    }
    document.execCommand('insertText', false, `\n${'\t'.repeat(level)}`)
    text.value = element.value
    schedule()
    return
  }
  if (event.key !== 'Tab' || event.ctrlKey || event.metaKey || event.altKey) return
  event.preventDefault()
  // Include descendants of the last selected item, even across blank drafts.
  const lastStart = end === 0 ? 0 : element.value.lastIndexOf('\n', Math.max(from, end - 1)) + 1
  const lastLine = element.value.slice(lastStart, to)
  const lastLevel = Math.max(0, depthOf(lastLine) - ((lastLine.replace(/^\t*/, '').startsWith(ANSWER_MARK) || lastLine.replace(/^\t*/, '').startsWith('↳ ')) ? 1 : 0))
  let cursor = to
  while (cursor < element.value.length) {
    const nextEnd = element.value.indexOf('\n', cursor + 1)
    const finish = nextEnd < 0 ? element.value.length : nextEnd
    const line = element.value.slice(cursor + 1, finish)
    if (line.trim() && depthOf(line) <= lastLevel) break
    to = finish
    cursor = finish
  }
  const selected = element.value.slice(from, to)
  const previousStart = from > 0 ? element.value.lastIndexOf('\n', from - 2) + 1 : 0
  const previous = from > 0 ? element.value.slice(previousStart, from - 1) : ''
  if (!event.shiftKey && (!previous.trim() || level > depthOf(previous) || level >= 64)) return
  if (event.shiftKey && level === 0) return
  const changed = selected.split('\n').map(line => event.shiftKey ? line.replace(/^\t/, '') : `\t${line}`).join('\n')
  let replaceEnd = to
  let replacement = changed
  let caret = from + Math.max(0, start - from + (event.shiftKey ? -1 : 1))
  if (event.shiftKey) {
    // Later siblings remain with the old parent; move this subtree after them.
    let tail = to
    while (tail < element.value.length) {
      const nextEnd = element.value.indexOf('\n', tail + 1)
      const finish = nextEnd < 0 ? element.value.length : nextEnd
      const line = element.value.slice(tail + 1, finish)
      if (line.trim() && depthOf(line) < level) break
      tail = finish
    }
    if (tail > to) {
      const following = element.value.slice(to + 1, tail)
      replacement = `${following}\n${changed}`
      replaceEnd = tail
      caret += following.length + 1
    }
  }
  element.setSelectionRange(from, replaceEnd)
  document.execCommand('insertText', false, replacement)
  text.value = element.value
  schedule()
  element.setSelectionRange(caret, caret)
}
function pasteOutline(event: ClipboardEvent) {
  const source = event.clipboardData?.getData('text/plain')
  const element = editor.value
  if (!source || !element || unsupported.value || !canEdit.value || !source.includes('\n')) return
  const start = element.selectionStart
  const from = start === 0 ? 0 : element.value.lastIndexOf('\n', start - 1) + 1
  const prefix = element.value.slice(from, start)
  if (prefix.trim()) return
  const raw = source.replace(/\r\n?/g, '\n').split('\n')
  const bullets = raw.some(line => /^\s*[-•]\s+/.test(line))
  const entries = raw.map(line => {
    const match = line.match(/^([\t ]*)(?:[-•]\s+)?(.*)$/)!
    const spaces = [...match[1]!].reduce((sum, char) => sum + (char === '\t' ? 2 : 1), 0)
    return { spaces, body: bullets ? match[2]! : line.slice(match[1]!.length) }
  })
  const levels = entries.filter(item => item.body.trim()).map(item => item.spaces)
  if (!levels.length) return
  const indentLevels = [...new Set(levels)].sort((a, b) => a - b)
  const normalized = entries.map(item => item.body ? `${'\t'.repeat(Math.min(64, indentLevels.indexOf(item.spaces)))}${item.body}` : '').join('\n')
  // Replace the current indentation with the pasted branch's relative indentation.
  event.preventDefault()
  const current = depthOf(prefix)
  const value = normalized.split('\n').map(line => line ? `${'\t'.repeat(current)}${line}` : '').join('\n')
  element.setSelectionRange(from, element.selectionEnd)
  document.execCommand('insertText', false, value)
  text.value = element.value
  schedule()
}
function closeTraining() {
  training.value = false
  nextTick(() => { measureIndent(); resizeEditor() })
}
function editInlineTable(id: string, side: 'front' | 'back', index: number) {
  if (!canEdit.value || unsupported.value || tableCard.value || saving.value || text.value !== savedText) return
  const card = persisted.value.find(item => item.id === id)
  if (!card) return
  const block = index >= 0 ? card[side]?.blocks?.[index] : undefined
  const data = block?.data as { rows?: unknown } | undefined
  if (index >= 0 && (block?.type !== 'table' || !data || !Array.isArray(data.rows) || !data.rows.length || !data.rows.every(row => Array.isArray(row) && row.length && row.every(cell => typeof cell === 'string')))) {
    actionError.value = 'Формат таблицы не поддерживается; данные сохранены.'; return
  }
  tableRows.value = data?.rows ? (data.rows as string[][]).map(row => [...row]) : [['', ''], ['', '']]
  tableBlockIndex.value = index
  tableSide.value = side
  tableCard.value = card
  tableError.value = ''
}
function resizeEditor() {
  nextTick(() => {
    if (!editor.value) return
    editor.value.style.height = 'auto'
    editor.value.style.height = `${Math.max(180, editor.value.scrollHeight)}px`
  })
}
function activateCard(id: string, side: 'front' | 'back', tableIndex?: number) {
  if (tableCard.value || saving.value) return
  const sorted = [...persisted.value].sort((a, b) => (a.position ?? Number.MAX_SAFE_INTEGER) - (b.position ?? Number.MAX_SAFE_INTEGER))
  const index = sorted.findIndex(card => card.id === id)
  try {
    const entry = parseOutline(text.value)[index]
    if (!entry) return
    cursorLine.value = side === 'back' && entry.answerLine !== undefined ? entry.answerLine : entry.line
    documentView.value = false
    nextTick(() => {
      const element = editor.value
      if (!element) return
      const lines = element.value.split('\n')
      const offset = lines.slice(0, cursorLine.value + 1).reduce((sum, line) => sum + line.length + 1, 0) - 1
      element.focus(); element.setSelectionRange(offset, offset); resizeEditor()
      if (tableIndex !== undefined) void openTable(side, tableIndex)
    })
  } catch { actionError.value = 'Не удалось открыть карточку для редактирования.' }
}
function warnUnsaved(event: BeforeUnloadEvent) {
  if (titleStatus.value !== 'saved' || saving.value || tableCard.value || text.value !== savedText) { event.preventDefault(); event.returnValue = '' }
}
onBeforeRouteLeave(async () => {
  if (saving.value || tableBusy.value || titleStatus.value !== 'saved') return false
  if (tableCard.value && !window.confirm('Закрыть таблицу без сохранения?')) return false
  if (text.value !== savedText) await save()
  return !failure.value && text.value === savedText
})
onMounted(async () => {
  window.addEventListener('beforeunload', warnUnsaved)
  window.addEventListener('resize', resizeEditor)
  try {
    const [result, user] = await Promise.all([api.request(apiEndpoints.decks.get(deckId)), api.request(apiEndpoints.users.me), list()])
    deck.value = result
    canEdit.value = result.ownerId === user.id
    persisted.value = [...cards.value]
    documentView.value = persisted.value.some(card => [card.front, card.back].some(side => (side?.blocks ?? []).some(block => block?.type === 'table')))
    text.value = persisted.value.map(lineOf).join('\n')
    savedText = text.value
    loaded.value = true
    await nextTick()
    measureIndent()
    resizeEditor()
    void document.fonts.ready.then(() => { measureIndent(); resizeEditor() })
    // Empty text-only items are unused; remove them after the initial load.
    if (canEdit.value && !unsupported.value && persisted.value.some(card => !lineOf(card).trim())) {
      savedText = `${text.value}\n`
      schedule()
    }
  } catch { failure.value = 'Не удалось загрузить коллекцию.' }
})
onBeforeUnmount(() => { clearTimeout(timer); clearTimeout(toastTimer); window.removeEventListener('beforeunload', warnUnsaved); window.removeEventListener('resize', resizeEditor) })
</script>

<template>
  <DeckTraining v-if="training" :cards="trainingCards" @close="closeTraining" />
  <EditorChrome v-else :title="deck?.title || ''" :status="loaded ? status : 'Загрузка…'" :help="help" :training="false" :editable="canEdit" :disabled="!loaded || !!tableCard || saving" @back="navigateTo('/')" @help="help = !help" @preview="openTraining" @answer="addAnswer" @table-front="openTable('front')" @table-back="openTable('back')" @retry="retryFailure">
    <main class="mx-auto min-w-0 max-w-[1000px] px-6 pb-16 pt-16">
      <DeckTitleEditor v-if="deck && canEdit" ref="titleEditor" :deck="deck" @saved="deck = $event" @sync-status="titleStatus = $event" />
      <h1 v-else-if="deck" class="mb-3 text-3xl font-semibold text-content">{{ deck.title }}</h1>
      <div v-if="toast" class="fixed bottom-6 right-6 z-50 max-w-sm rounded-control border border-divider bg-raised p-4 text-content shadow-lg" role="alert"><span>{{ toast }}</span> <button v-if="failure && loaded" type="button" class="ml-2 text-link underline" @click="retryFailure">Повторить</button><button type="button" class="ml-2 text-link underline" @click="toast = ''">Закрыть</button></div>
      <p v-if="unsupported" class="my-4 text-muted" role="status">В этой коллекции есть сложное содержимое. Для его сохранности текст доступен только для просмотра.</p>
      <div v-if="loaded && !training" class="relative mt-6">
        <InlineDocument v-if="documentView && text === savedText" :cards="persisted" :editable="canEdit && !unsupported && !saving" :can-clear="canEdit && !saving" :editing-id="tableCard?.id" :editing-side="tableSide" :editing-index="tableBlockIndex" :rows="tableRows" :busy="tableBusy" error="" @edit="activateCard" @table="editInlineTable" @update:rows="tableRows = $event" @save="saveTable" @cancel="tableCard = null" @clear="clearDocument" />
        <label v-if="!documentView || text !== savedText" for="notebook" class="sr-only">Блокнот коллекции</label>
        <div v-if="!documentView || text !== savedText" class="notebook-wrap">
          <div class="notebook-mirror" aria-hidden="true"><div :style="{ transform: `translateY(-${scrollTop}px)` }"><div v-for="(line, index) in mirrorLines" :key="index" class="notebook-line" :style="{ '--depth': depthOf(line), '--tab-width': `${tabWidth}px` }">{{ line || '\u200b' }}</div></div></div>
          <textarea id="notebook" ref="editor" v-model="text" :readonly="unsupported || !canEdit || !!tableCard" spellcheck="true" placeholder="Начните писать…" class="notebook" @beforeinput="captureBeforeInput" @input="handleEditorInput" @click="rememberCursor" @keyup="rememberCursor" @select="rememberCursor" @keydown="indent" @paste="pasteOutline" @blur="editorBlur" @scroll="scrollTop = ($event.target as HTMLTextAreaElement).scrollTop" />
        </div>
        <div v-if="!documentView && !tableCard && selectedCard" class="mt-4 space-y-3">
          <div v-for="side in (['front', 'back'] as const)" :key="side">
            <div v-for="table in visibleTables(side)" :key="table.index" class="mb-4 overflow-x-auto">
              <div class="mb-2 flex items-center gap-3 text-sm text-muted"><span>Таблица {{ side === 'front' ? 'вопроса' : 'ответа' }}</span><button v-if="canEdit" type="button" class="min-h-11 text-link underline" @mousedown.prevent @click="openTable(side, table.index)">Изменить</button></div>
              <table class="border-collapse text-left"><tbody><tr v-for="(row, rowIndex) in table.rows" :key="rowIndex"><td v-for="(cell, columnIndex) in row" :key="columnIndex" class="border border-divider px-3 py-2 whitespace-pre-wrap">{{ cell }}</td></tr></tbody></table>
            </div>
          </div>
        </div>
        <p v-if="help" class="mt-4 text-sm text-muted">Выберите вопрос и нажмите «Добавить ответ». Enter — новая карточка · Tab и Shift+Tab — вложенность · Esc — выход.</p>
        <section v-if="tableCard && !documentView" class="mt-6 space-y-4 border-t border-divider pt-5" aria-label="Таблица карточки">
          <h2 class="text-lg font-semibold">Таблица: {{ tableSide === 'front' ? 'вопрос' : 'ответ' }}</h2>
          <CardTableEditor v-model="tableRows" :disabled="tableBusy" />
          <div class="flex gap-3"><button type="button" :disabled="tableBusy" class="min-h-11 rounded-control bg-brand-primary px-4 text-content disabled:opacity-50" @click="saveTable">Сохранить таблицу</button><button type="button" :disabled="tableBusy" class="min-h-11 px-4 text-muted" @click="tableCard = null">Отмена</button></div>
        </section>

      </div>
    </main>
  </EditorChrome>
</template>

<style scoped>
.notebook-wrap { position: relative; }
.notebook-mirror { font-family: inherit; font-size: 1rem; position: absolute; inset: 0; overflow: hidden; pointer-events: none; padding: 8px 8px 8px 28px; color: transparent; line-height: 1.8; white-space: pre-wrap; overflow-wrap: anywhere; tab-size: 4; }
.notebook-line { position: relative; min-height: 1.8em; }
.notebook-line::before { content: '•'; position: absolute; left: calc(var(--depth) * var(--tab-width) - 18px); color: var(--color-focus); }
.notebook { font-family: inherit; font-size: 1rem; position: relative; display: block; width: 100%; min-height: 180px; resize: none; overflow: hidden; border: 0; background: transparent; color: var(--color-text); padding: 8px 8px 8px 28px; line-height: 1.8; white-space: pre-wrap; overflow-wrap: anywhere; tab-size: 4; }
.notebook:focus-visible { outline: none; caret-color: var(--color-focus); }
.notebook::placeholder { color: var(--color-muted); }
</style>
