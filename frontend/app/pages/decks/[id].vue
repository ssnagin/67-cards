<script setup lang="ts">
import AppIcon from '~/components/base/AppIcon.vue'
import BrandLogo from '~/components/brand/BrandLogo.vue'
import DeckTitleEditor from '~/components/content/DeckTitleEditor.vue'
import { useApi } from '~/composables/api/useApi'
import { useCards } from '~/composables/content/useCards'
import { apiEndpoints } from '~/utils/apiEndpoints'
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
const editor = ref<HTMLTextAreaElement | null>(null)
let timer: ReturnType<typeof setTimeout> | undefined
let savedText = ''
const persisted = shallowRef<Card[]>([])
const sideText = (side?: CardSide) => side?.blocks?.find(block => block?.type === 'text')?.content ?? ''
const contentOf = (card: Card) => `${sideText(card.front)}${sideText(card.back) ? ` → ${sideText(card.back)}` : ''}`
const lineOf = (card: Card) => `${'\t'.repeat(Math.min(64, Math.max(0, card.depth ?? 0)))}${contentOf(card)}`
const depthOf = (line: string) => line.match(/^\t*/)?.[0].length ?? 0
const contentOfLine = (line: string) => line.replace(/^\t*/, '')
const mirrorLines = computed(() => text.value.split('\n'))
const scrollTop = ref(0)
// A plain-text view cannot safely represent other blocks or embedded line breaks.
const unsupported = computed(() => persisted.value.some(card => [card.front, card.back].some(side => {
  const blocks = side?.blocks ?? []
  return blocks.length > 1 || blocks.some(block => block?.type !== 'text' || /[\r\n]/.test(block.content ?? ''))
}) || sideText(card.front).includes(' → ') || sideText(card.front).startsWith('\t') || (card.depth ?? 0) < 0 || (card.depth ?? 0) > 64))
const status = computed(() => failure.value ? 'Не удалось сохранить' : saving.value || text.value !== savedText ? 'Сохраняем…' : 'Сохранено')
function sideWithText(side: CardSide | undefined, value: string): CardSide {
  const blocks = [...(side?.blocks ?? [])]
  const i = blocks.findIndex(block => block?.type === 'text')
  if (i < 0) { if (value) blocks.push({ type: 'text', content: value }) }
  else blocks[i] = { ...blocks[i]!, content: value }
  return { ...side, blocks }
}
function parseLine(line: string) {
  const content = contentOfLine(line)
  const separator = content.indexOf(' → ')
  return separator < 0 ? [content, ''] : [content.slice(0, separator), content.slice(separator + 3)]
}
function schedule() {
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
  const lines = sent.split('\n').filter(line => line.trim())
  if (lines.some((line, index) => depthOf(line) > 64 || depthOf(line) > (index ? depthOf(lines[index - 1]!) + 1 : 0))) {
    failure.value = 'У вложенной карточки должен быть родитель. Исправьте отступ.'
    saving.value = false
    return
  }
  // Match unchanged lines first so pasting or deleting lines does not shift card identities.
  const available = [...persisted.value].sort((a, b) => (a.position ?? Number.MAX_SAFE_INTEGER) - (b.position ?? Number.MAX_SAFE_INTEGER))
  const matched: (Card | undefined)[] = Array(lines.length).fill(undefined)
  // Preserve identity by position when only indentation changed, even for duplicate text.
  if (available.length === lines.length) {
    for (let i = 0; i < lines.length; i++) {
      const card = available.find(item => item.position === i)
      if (card && contentOf(card) === contentOfLine(lines[i]!)) {
        matched[i] = card
        available.splice(available.indexOf(card), 1)
      }
    }
  }
  lines.forEach((line, i) => {
    if (matched[i]) return
    const index = available.findIndex(card => lineOf(card) === line)
    if (index >= 0) matched[i] = available.splice(index, 1)[0]
  })
  // Indentation is structural: moving a subtree must retain card identities.
  for (let i = 0; i < lines.length; i++) {
    if (matched[i]) continue
    const index = available.findIndex(card => contentOf(card) === contentOfLine(lines[i]!))
    if (index >= 0) matched[i] = available.splice(index, 1)[0]
  }
  const changedCount = matched.filter(item => !item).length
  if (available.length && changedCount && (available.length !== changedCount || changedCount > 1)) {
    failure.value = 'Не удалось однозначно сопоставить изменённые строки. Отмените изменение и внесите его по частям.'
    saving.value = false
    return
  }
  for (let i = 0; i < matched.length; i++) if (!matched[i] && available.length) matched[i] = available.shift()
  try {
    for (let i = 0; i < lines.length; i++) {
      const [front = '', back = ''] = parseLine(lines[i]!)
      const old = matched[i]
      const card: Card = { ...(old ?? { id: '', deckId, front: { blocks: [] }, back: { blocks: [] } }), position: i, depth: depthOf(lines[i]!), front: sideWithText(old?.front, front), back: sideWithText(old?.back, back) }
      if (!old) {
        const created = await create(card) as Card
        persisted.value = [...persisted.value, created]
      } else if (lineOf(old) !== lines[i] || old.position !== i || (old.depth ?? 0) !== depthOf(lines[i]!)) {
        const changed = await update(old.id, card) as Card
        persisted.value = persisted.value.map(item => item.id === old.id ? changed : item)
      }
    }
    for (const old of available) {
      await remove(old.id)
      persisted.value = persisted.value.filter(card => card.id !== old.id)
    }
    savedText = sent
  } catch {
    failure.value = 'Изменения не сохранены. Проверьте соединение и повторите попытку.'
  } finally {
    saving.value = false
    if (!failure.value && text.value !== savedText) schedule()
  }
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
  const level = depthOf(element.value.slice(from, to))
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
  const lastLevel = depthOf(element.value.slice(lastStart, to))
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
function warnUnsaved(event: BeforeUnloadEvent) {
  if (saving.value || text.value !== savedText) { event.preventDefault(); event.returnValue = '' }
}
onBeforeRouteLeave(async () => {
  if (saving.value) return false
  if (text.value !== savedText) await save()
  return !failure.value && text.value === savedText
})
onMounted(async () => {
  window.addEventListener('beforeunload', warnUnsaved)
  try {
    const [result, user] = await Promise.all([api.request(apiEndpoints.decks.get(deckId)), api.request(apiEndpoints.users.me), list()])
    deck.value = result
    canEdit.value = result.ownerId === user.id
    persisted.value = [...cards.value]
    text.value = persisted.value.map(lineOf).join('\n')
    savedText = text.value
    loaded.value = true
    // Empty text-only items are unused; remove them after the initial load.
    if (canEdit.value && !unsupported.value && persisted.value.some(card => !lineOf(card).trim())) {
      savedText = `${text.value}\n`
      schedule()
    }
  } catch { failure.value = 'Не удалось загрузить коллекцию.' }
})
onBeforeUnmount(() => { clearTimeout(timer); window.removeEventListener('beforeunload', warnUnsaved) })
</script>

<template>
  <div class="min-h-dvh">
    <header class="border-b border-divider bg-surface">
      <div class="mx-auto flex min-h-[72px] max-w-[1312px] items-center px-6 sm:px-16">
        <BrandLogo /><span class="mx-4 h-9 w-px bg-divider" aria-hidden="true" />
        <NuxtLink to="/" class="inline-flex min-h-11 items-center gap-2 text-link focus-visible:outline focus-visible:outline-2 focus-visible:outline-focus"><AppIcon name="arrow-left" :size="24" /><span>{{ deck?.title || 'Коллекции' }}</span></NuxtLink>
        <span class="ml-auto pl-4 text-sm text-muted" role="status">{{ loaded ? status : 'Загрузка…' }}</span>
      </div>
    </header>
    <main class="mx-auto max-w-[880px] px-6 pb-16 pt-12">
      <DeckTitleEditor v-if="deck && canEdit" :deck="deck" @saved="deck = $event" />
      <h1 v-else-if="deck" class="mb-3 text-3xl font-semibold text-content">{{ deck.title }}</h1>
      <p v-if="failure" class="my-4 text-danger" role="alert">{{ failure }} <button v-if="loaded" class="underline" type="button" @click="save">Повторить</button></p>
      <p v-if="unsupported" class="my-4 text-muted" role="status">В этой коллекции есть сложное содержимое. Для его сохранности текст доступен только для просмотра.</p>
      <div v-if="loaded" class="relative mt-6">
        <label for="notebook" class="sr-only">Блокнот коллекции</label>
        <div class="notebook-wrap">
          <div class="notebook-mirror" aria-hidden="true"><div :style="{ transform: `translateY(-${scrollTop}px)` }"><div v-for="(line, index) in mirrorLines" :key="index" class="notebook-line" :style="{ '--depth': depthOf(line) }">{{ line || '\u200b' }}</div></div></div>
          <textarea id="notebook" ref="editor" v-model="text" :readonly="unsupported || !canEdit" spellcheck="true" placeholder="Начните писать…" class="notebook" @input="schedule" @keydown="indent" @paste="pasteOutline" @blur="save" @scroll="scrollTop = ($event.target as HTMLTextAreaElement).scrollTop" />
        </div>
        <div class="mt-4 flex justify-end">
          <button type="button" class="min-h-11 px-3 text-sm text-muted hover:text-content focus-visible:outline focus-visible:outline-2 focus-visible:outline-focus" :aria-expanded="help" @click="help = !help">Управление ⌨</button>
        </div>
        <p v-if="help" class="text-right text-sm text-muted">Enter — новая строка · Tab и Shift+Tab — отступ · Esc — выход · « → » разделяет вопрос и ответ</p>
      </div>
    </main>
  </div>
</template>

<style scoped>
.notebook-wrap { position: relative; }
.notebook-mirror { position: absolute; inset: 0; overflow: hidden; pointer-events: none; padding: 8px 8px 8px 28px; color: transparent; line-height: 1.8; white-space: pre-wrap; overflow-wrap: anywhere; tab-size: 2; }
.notebook-line { position: relative; min-height: 1.8em; }
.notebook-line::before { content: '•'; position: absolute; left: calc(var(--depth) * 2ch - 16px); color: var(--color-focus); }
.notebook { position: relative; display: block; width: 100%; min-height: 55vh; resize: vertical; border: 0; background: transparent; color: var(--color-text); padding: 8px 8px 8px 28px; line-height: 1.8; white-space: pre-wrap; overflow-wrap: anywhere; tab-size: 2; }
.notebook:focus-visible { outline: 2px solid var(--color-focus); outline-offset: 2px; }
.notebook::placeholder { color: var(--color-muted); }
</style>
