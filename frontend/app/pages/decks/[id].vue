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
const lineOf = (card: Card) => `${sideText(card.front)}${sideText(card.back) ? ` → ${sideText(card.back)}` : ''}`
// A plain-text view cannot safely represent other blocks or embedded line breaks.
const unsupported = computed(() => persisted.value.some(card => [card.front, card.back].some(side => {
  const blocks = side?.blocks ?? []
  return blocks.length > 1 || blocks.some(block => block?.type !== 'text' || /[\r\n]/.test(block.content ?? ''))
}) || sideText(card.front).includes(' → ')))
const status = computed(() => failure.value ? 'Не удалось сохранить' : saving.value || text.value !== savedText ? 'Сохраняем…' : 'Сохранено')
function sideWithText(side: CardSide | undefined, value: string): CardSide {
  const blocks = [...(side?.blocks ?? [])]
  const i = blocks.findIndex(block => block?.type === 'text')
  if (i < 0) { if (value) blocks.push({ type: 'text', content: value }) }
  else blocks[i] = { ...blocks[i]!, content: value }
  return { ...side, blocks }
}
function parseLine(line: string) {
  const separator = line.indexOf(' → ')
  return separator < 0 ? [line, ''] : [line.slice(0, separator), line.slice(separator + 3)]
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
  // Match unchanged lines first so pasting or deleting lines does not shift card identities.
  const available = [...persisted.value]
  const matched: (Card | undefined)[] = lines.map(line => {
    const index = available.findIndex(card => lineOf(card) === line)
    return index < 0 ? undefined : available.splice(index, 1)[0]
  })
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
      const card: Card = { ...(old ?? { id: '', deckId, front: { blocks: [] }, back: { blocks: [] } }), position: i, front: sideWithText(old?.front, front), back: sideWithText(old?.back, back) }
      if (!old) {
        const created = await create(card) as Card
        persisted.value = [...persisted.value, created]
      } else if (lineOf(old) !== lines[i] || old.position !== i) {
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
  if (event.key !== 'Tab' || event.isComposing || !editor.value || unsupported.value || !canEdit.value) return
  event.preventDefault()
  const element = editor.value
  const start = element.selectionStart
  const end = element.selectionEnd
  const from = start === 0 ? 0 : element.value.lastIndexOf('\n', start - 1) + 1
  const to = element.value.indexOf('\n', end)
  const finish = to < 0 ? element.value.length : to
  const selected = element.value.slice(from, finish)
  const changed = selected.split('\n').map(line => event.shiftKey ? line.replace(/^(\t| {1,2})/, '') : `\t${line}`).join('\n')
  element.setRangeText(changed, from, finish, 'select')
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
        <textarea id="notebook" ref="editor" v-model="text" :readonly="unsupported || !canEdit" spellcheck="true" placeholder="Начните писать…" class="notebook" @input="schedule" @keydown="indent" @blur="save" />
        <div class="mt-4 flex justify-end">
          <button type="button" class="min-h-11 px-3 text-sm text-muted hover:text-content focus-visible:outline focus-visible:outline-2 focus-visible:outline-focus" :aria-expanded="help" @click="help = !help">Управление ⌨</button>
        </div>
        <p v-if="help" class="text-right text-sm text-muted">Enter — новая строка · Tab и Shift+Tab — отступ · Esc — выход · « → » разделяет вопрос и ответ</p>
      </div>
    </main>
  </div>
</template>

<style scoped>
.notebook { display: block; width: 100%; min-height: 55vh; resize: vertical; border: 0; background: transparent; color: var(--color-text); padding: 8px; line-height: 1.8; white-space: pre-wrap; overflow-wrap: anywhere; tab-size: 2; }
.notebook:focus-visible { outline: 2px solid var(--color-focus); outline-offset: 2px; }
.notebook::placeholder { color: var(--color-muted); }
</style>
