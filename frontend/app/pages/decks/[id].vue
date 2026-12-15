<script setup lang="ts">
import EditorChrome from '~/components/content/EditorChrome.vue'
import DeckTitleEditor from '~/components/content/DeckTitleEditor.vue'
import DeckTraining from '~/components/content/DeckTraining.vue'
import CardListItem from '~/components/content/CardListItem.vue'
import AppIcon from '~/components/base/AppIcon.vue'
import { useApi } from '~/composables/api/useApi'
import { useCards } from '~/composables/content/useCards'
import { apiEndpoints, type DeckCategory } from '~/utils/apiEndpoints'
import { normalizeCard, isSupportedCard } from '~/utils/content/legacy'
import { docFromText, cardContentFromDoc } from '~/utils/content/richText'
import type { Card } from '~/types/content/card'
import type { Deck } from '~/types/content/deck'

const route = useRoute()
const deckId = route.params.id as string
const api = useApi()
const { cards, list, create, update, remove } = useCards(deckId)

const deck = ref<Deck | null>(null)
const categories = ref<DeckCategory[]>([])
const categoryTitle = ref('')
const categorySearch = ref('')
const categoryBusy = ref(false)
const categoryTimers = new Map<string, ReturnType<typeof setTimeout>>()
const categoryRequests = new Map<string, Promise<unknown>>()
const categoryDirtyIds = ref<Set<string>>(new Set())
const visibleCategories = computed(() => categories.value.filter(category => category.title.toLocaleLowerCase('ru').includes(categorySearch.value.trim().toLocaleLowerCase('ru'))))
async function createCategory() {
  const title = categoryTitle.value.trim()
  if (!title || categoryBusy.value) return
  categoryBusy.value = true
  try { const category = await api.request(apiEndpoints.categories(deckId).create, { body: { title } }); categories.value = [...categories.value, category]; categoryTitle.value = '' }
  catch { showToast('Не удалось создать категорию.') }
  finally { categoryBusy.value = false }
}
function renameCategory(category: DeckCategory, title: string) {
  categories.value = categories.value.map(item => item.id === category.id ? { ...item, title } : item)
  categoryDirtyIds.value = new Set([...categoryDirtyIds.value, category.id])
  clearTimeout(categoryTimers.get(category.id))
  const timer = setTimeout(async () => {
    if (!title.trim()) { showToast('Название категории не может быть пустым.'); return }
    const request = (categoryRequests.get(category.id) ?? Promise.resolve()).catch(() => undefined).then(() => api.request(apiEndpoints.categories(deckId).rename(category.id), { body: { title: title.trim() } }))
    categoryRequests.set(category.id, request)
    try { await request; if (categoryTimers.get(category.id) === timer) { categoryTimers.delete(category.id); categoryDirtyIds.value = new Set([...categoryDirtyIds.value].filter(value => value !== category.id)) } }
    catch { showToast('Не удалось сохранить название категории.') }
    finally { if (categoryRequests.get(category.id) === request) categoryRequests.delete(category.id) }
  }, 800)
  categoryTimers.set(category.id, timer)
}
async function flushCategoryTitles() {
  for (const [id, timer] of categoryTimers) {
    clearTimeout(timer)
    const category = categories.value.find(item => item.id === id)
    if (!category || !category.title.trim()) { showToast('Введите название категории.'); return false }
    try {
      await categoryRequests.get(id)?.catch(() => undefined)
      await api.request(apiEndpoints.categories(deckId).rename(id), { body: { title: category.title.trim() } })
      if (categoryTimers.get(id) === timer) { categoryTimers.delete(id); categoryDirtyIds.value = new Set([...categoryDirtyIds.value].filter(value => value !== id)) }
    } catch { showToast('Не удалось сохранить название категории.'); return false }
  }
  return categoryTimers.size === 0
}
async function moveCategory(category: DeckCategory, offset: number) {
  if (categoryBusy.value || !(await flushCategoryTitles())) return
  const items = [...categories.value]; const from = items.findIndex(item => item.id === category.id); const to = from + offset
  if (from < 0 || to < 0 || to >= items.length) return
  const [item] = items.splice(from, 1); if (!item) return; items.splice(to, 0, item)
  categoryBusy.value = true
  try { categories.value = await api.request(apiEndpoints.categories(deckId).reorder, { body: { ids: items.map(value => value.id) } }) }
  catch { showToast('Не удалось изменить порядок категорий.') }
  finally { categoryBusy.value = false }
}
async function deleteCategory(category: DeckCategory) {
  if (categoryBusy.value || !window.confirm(`Удалить категорию «${category.title}»? Сначала переместите из неё карточки.`) || !(await flushCategoryTitles())) return
  const handle = activeHandle()
  if (handle && !(await handle.flush())) { showToast('Не удалось сохранить карточку.'); return }
  categoryBusy.value = true
  try { await api.request(apiEndpoints.categories(deckId).delete(category.id)); categories.value = categories.value.filter(item => item.id !== category.id) }
  catch (failure) { showToast((failure as { data?: { message?: string } }).data?.message || 'Не удалось удалить категорию.') }
  finally { categoryBusy.value = false }
}
const settingsOpen = ref(false)
const settingsTitle = ref('')
const settingsMode = ref<'QUIZ' | 'JEOPARDY'>('QUIZ')
const settingsBusy = ref(false)
const settingsError = ref('')
let settingsSaveTimer: ReturnType<typeof setTimeout> | undefined
const settingsDirty = computed(() => !!deck.value && (settingsTitle.value.trim() !== deck.value.title || ((deck.value.type === 'QUIZ' || deck.value.type === 'JEOPARDY') && settingsMode.value !== deck.value.type)))
function scheduleSettingsSave() {
  clearTimeout(settingsSaveTimer)
  if (!settingsOpen.value || settingsBusy.value || !settingsDirty.value || !settingsTitle.value.trim()) return
  settingsSaveTimer = setTimeout(() => { void saveSettings(false) }, 800)
}
watch([settingsTitle, settingsMode, settingsOpen], scheduleSettingsSave)
watch(settingsBusy, busy => { if (!busy && !settingsError.value) scheduleSettingsSave() })
const canEdit = ref(false)
const loaded = ref(false)
const failure = ref('')
const cardStatus = ref<'saved' | 'saving' | 'dirty' | 'error'>('saved')
const recentDecks = ref<Deck[]>([])
const training = ref(false)
const trainingCards = ref<Card[]>([])
const titleStatus = ref<'saved' | 'saving' | 'error' | 'dirty'>('saved')
const activeCardId = ref<string | null>(null)
const readOnlyIds = ref<Set<string>>(new Set())
const titleEditor = ref<{ retry: () => void } | null>(null)
const toast = ref('')
let toastTimer: ReturnType<typeof setTimeout> | undefined

// Один handle на карточку (flush/isDirty), ключ — card.id. CardListItem сам
// регистрирует/снимает свой handle (onMounted/onBeforeUnmount) через prop `register`,
// поэтому здесь нет функционального ref в v-for — источник поломки Vue при
// переключении v-if/v-else между компонентом и элементом.
interface EditorHandle { flush: () => Promise<boolean>; isDirty: () => boolean }
const cardHandles = new Map<string, EditorHandle>()

function registerCardHandle(id: string, handle: EditorHandle | null) {
  if (handle) cardHandles.set(id, handle)
  else cardHandles.delete(id)
}

function activeHandle(): EditorHandle | undefined {
  return activeCardId.value ? cardHandles.get(activeCardId.value) : undefined
}

function showToast(message: string) {
  if (!message) return
  toast.value = message
  clearTimeout(toastTimer)
  toastTimer = setTimeout(() => { toast.value = '' }, 5000)
}

const status = computed(() =>
  titleStatus.value === 'error' || cardStatus.value === 'error' ? 'Не удалось сохранить'
    : titleStatus.value === 'saving' || cardStatus.value === 'saving' || titleStatus.value === 'dirty' || cardStatus.value === 'dirty' || categoryDirtyIds.value.size > 0 ? 'Сохраняем…'
      : 'Сохранено',
)

function isReadOnly(card: Card): boolean {
  return readOnlyIds.value.has(card.id) || !isSupportedCard(card) || !canEdit.value
}

// Персист для CardEditor: полная замена карточки; на успехе обновляем список (иначе
// read-only рендер/тренировка покажут устаревшие данные, а повторное открытие откатит сервер).
async function persistCard(card: Card): Promise<Card> {
  const current = cards.value.find(item => item.id === card.id)
  const saved = await update(card.id, { ...card, position: current?.position ?? card.position })
  cards.value = cards.value.map(c => c.id === saved.id ? saved : c)
  if (deck.value) {
    recentDecks.value = [deck.value, ...recentDecks.value.filter(item => item.id !== deckId)].slice(0, 10)
    try { localStorage.setItem('recent-decks', JSON.stringify(recentDecks.value.map(item => item.id))) } catch { /* История остаётся в памяти. */ }
  }
  return saved
}

async function setActive(cardId: string | null) {
  if (activeCardId.value === cardId) return
  // Не теряем незафлашенные правки активной карточки; при ошибке — не переключаем.
  const handle = activeHandle()
  if (handle && !(await handle.flush())) return
  activeCardId.value = cardId
  cardStatus.value = 'saved'
}

function openSettings() {
  if (!deck.value || titleStatus.value !== 'saved') return
  settingsTitle.value = deck.value.title
  settingsMode.value = deck.value.type === 'JEOPARDY' ? 'JEOPARDY' : 'QUIZ'
  settingsError.value = ''
  settingsOpen.value = true
}
async function saveSettings(close = true) {
  if (!deck.value || settingsBusy.value) return
  const title = settingsTitle.value.trim()
  if (!title) { settingsError.value = 'Укажите название коллекции.'; return }
  settingsBusy.value = true
  settingsError.value = ''
  try {
    const handle = activeHandle()
    if (handle && !(await handle.flush())) throw new Error('card')
    if (deck.value.type === 'QUIZ' || deck.value.type === 'JEOPARDY') {
      if (title !== deck.value.title || settingsMode.value !== deck.value.type) {
        const wasJeopardy = deck.value.type === 'JEOPARDY'
        deck.value = await api.request(apiEndpoints.decks.gameMode(deckId), { body: { title, type: settingsMode.value } })
        if (!wasJeopardy && deck.value.type === 'JEOPARDY') categories.value = await api.request(apiEndpoints.categories(deckId).list)
      }
    } else if (title !== deck.value.title) {
      deck.value = await api.request(apiEndpoints.decks.update(deckId), { body: { title } })
    }
    if (close && !settingsDirty.value) settingsOpen.value = false
  } catch {
    settingsError.value = 'Не удалось сохранить настройки. Повторите попытку.'
  } finally { settingsBusy.value = false }
}

async function addCard(initialText = '') {
  if (!canEdit.value) return
  const handle = activeHandle()
  if (handle && !(await handle.flush())) { showToast('Не удалось сохранить текущую карточку.'); return }
  try {
    const { front, back } = cardContentFromDoc(docFromText(initialText))
    const created = await create({ id: '', deckId, front, back })
    cards.value = [...cards.value, created]
    activeCardId.value = created.id
  } catch {
    showToast('Не удалось создать карточку.')
  }
}

// Композер «новая карточка» внизу списка: пишете и жмёте Enter (или уходите с поля) —
// создаётся карточка с этим текстом в вопросе. Как «новый блок» в Notion.
const newCardDraft = ref('')
function commitNewCard() {
  const value = newCardDraft.value
  newCardDraft.value = ''
  if (!value.trim()) { void addCard(''); return }
  void addCard(value)
}
function onNewCardKeydown(event: KeyboardEvent) {
  if (event.key === 'Enter' && !event.shiftKey) {
    event.preventDefault()
    commitNewCard()
  }
}

async function removeCard(cardId: string) {
  if (!window.confirm('Удалить карточку? Это действие нельзя отменить.')) return
  // Удаляемая активная карточка не нуждается во flush — её черновик уходит вместе с ней.
  if (activeCardId.value === cardId) activeCardId.value = null
  try {
    await remove(cardId)
    cards.value = cards.value.filter(card => card.id !== cardId)
  } catch {
    showToast('Не удалось удалить карточку.')
  }
}

// --- Перетаскивание карточек (реордер по position) ---
const draggingId = ref<string | null>(null)
const dragOverId = ref<string | null>(null)
const reordering = ref(false)

function onCardDragStart(cardId: string, event: DragEvent) {
  if (reordering.value || !canEdit.value || isReadOnlyById(cardId)) { event.preventDefault(); return }
  draggingId.value = cardId
  event.dataTransfer?.setData('text/plain', cardId)
  if (event.dataTransfer) {
    event.dataTransfer.effectAllowed = 'move'
    // В браузере за курсором следует вся карточка, а не только ручка.
    const cardElement = (event.currentTarget as HTMLElement).closest('li')
    if (cardElement) event.dataTransfer.setDragImage(cardElement, 24, 24)
  }
}

function onCardDragOver(cardId: string, event: DragEvent) {
  if (!draggingId.value || draggingId.value === cardId) return
  event.preventDefault()
  if (event.dataTransfer) event.dataTransfer.dropEffect = 'move'
  dragOverId.value = cardId
}

async function onCardDrop(targetId: string, event: DragEvent) {
  const fromId = draggingId.value
  if (!fromId) return
  event.preventDefault()
  draggingId.value = null
  dragOverId.value = null
  if (fromId === targetId) return
  const from = cards.value.findIndex(c => c.id === fromId)
  const to = cards.value.findIndex(c => c.id === targetId)
  if (from < 0 || to < 0) return
  await reorderCard(from, to)
}

function onCardDragEnd() {
  draggingId.value = null
  dragOverId.value = null
}

function isReadOnlyById(cardId: string): boolean {
  const card = cards.value.find(c => c.id === cardId)
  return !card || isReadOnly(card)
}

// Перемещает карточку и персистит новый порядок (position = индекс).
async function reorderCard(from: number, to: number) {
  if (reordering.value) return
  reordering.value = true
  const handle = activeHandle()
  if (handle && !(await handle.flush())) {
    reordering.value = false
    showToast('Не удалось сохранить текущую карточку.')
    return
  }
  const next = [...cards.value]
  const [moved] = next.splice(from, 1)
  if (!moved) { reordering.value = false; return }
  next.splice(to, 0, moved)
  cards.value = next.map((card, index) => ({ ...card, position: index }))
  // Сохраняем позиции всех карточек, включая старые записи без позиции.
  try {
    for (const [index, card] of next.entries()) {
      await update(card.id, { ...card, position: index })
    }
    await list()
  } catch {
    showToast('Не удалось сохранить порядок карточек.')
    try { await list() } catch { showToast('Не удалось обновить список карточек.') }
  } finally {
    reordering.value = false
  }
}

async function openTraining() {
  const handle = activeHandle()
  if (handle && !(await handle.flush())) { showToast('Не удалось сохранить изменения.'); return }
  trainingCards.value = [...cards.value]
  training.value = true
}

function retry() {
  if (titleStatus.value === 'error') { titleEditor.value?.retry(); return }
  const handle = activeHandle()
  if (handle) void handle.flush()
  else void list()
}

function warnUnsaved(event: BeforeUnloadEvent) {
  if (titleStatus.value !== 'saved' || activeHandle()?.isDirty() || settingsBusy.value || settingsDirty.value && settingsOpen.value || categoryTimers.size > 0) {
    event.preventDefault()
    event.returnValue = ''
  }
}

function onKeydown(event: KeyboardEvent) {
  if (event.key === 'Escape' && activeCardId.value) void setActive(null)
}

onBeforeRouteLeave(async () => {
  clearTimeout(settingsSaveTimer)
  if (!(await flushCategoryTitles())) return false
  if (settingsBusy.value) return false
  if (settingsOpen.value && settingsDirty.value) { await saveSettings(false); if (settingsDirty.value) return false }
  const handle = activeHandle()
  if (handle && !(await handle.flush())) return false
})

onMounted(async () => {
  window.addEventListener('beforeunload', warnUnsaved)
  window.addEventListener('keydown', onKeydown)
  try {
    const [result, user] = await Promise.all([
      api.request(apiEndpoints.decks.get(deckId)),
      api.request(apiEndpoints.users.me),
      list(),
    ])
    deck.value = result
    if (result.type === 'JEOPARDY') categories.value = await api.request(apiEndpoints.categories(deckId).list)
    canEdit.value = result.ownerId === user.id
    // Ленивая нормализация legacy-карточек (стрелки `->` в front при пустом back).
    const normalized = cards.value.map(card => normalizeCard(card))
    cards.value = normalized.map(item => item.card)
    normalized.forEach((item, index) => {
      if (item.readOnly) readOnlyIds.value.add(cards.value[index]!.id)
    })
    try {
      const stored = JSON.parse(localStorage.getItem('recent-decks') || '[]')
      const ids: string[] = Array.isArray(stored) ? stored.filter(id => typeof id === 'string').slice(0, 10) : []
      const results = await Promise.allSettled(ids.map(id => api.request(apiEndpoints.decks.get(id))))
      recentDecks.value = results.flatMap(result => result.status === 'fulfilled' ? [result.value] : [])
    } catch { recentDecks.value = [] }
    loaded.value = true
  } catch {
    failure.value = 'Не удалось загрузить коллекцию.'
  }
})

onBeforeUnmount(() => {
  clearTimeout(toastTimer)
  clearTimeout(settingsSaveTimer)
  for (const timer of categoryTimers.values()) clearTimeout(timer)
  window.removeEventListener('beforeunload', warnUnsaved)
  window.removeEventListener('keydown', onKeydown)
})
</script>

<template>
  <DeckTraining v-if="training" :cards="trainingCards" :quiz="deck?.type === 'QUIZ'" @close="training = false" />
  <EditorChrome
    v-else
    :title="deck?.title || ''"
    :status="loaded ? status : 'Загрузка…'"
    :training="false"
    :preview-label="deck?.type === 'QUIZ' ? 'Предпросмотр викторины' : undefined"
    :disabled="!loaded"
    @back="navigateTo('/')"
    @preview="openTraining"
    @retry="retry"
  >
    <template #tools>
      <button v-if="canEdit" type="button" class="grid h-11 w-11 place-items-center rounded-control text-muted hover:bg-raised focus-visible:outline focus-visible:outline-2 focus-visible:outline-focus" aria-label="Настройки коллекции" title="Настройки коллекции" :disabled="titleStatus !== 'saved'" @click="openSettings"><AppIcon name="settings" :size="20" /></button>
    </template>
    <template #sidebar>
      <section class="mt-8" aria-label="Последние отредактированные коллекции">
        <h2 class="text-sm font-semibold text-content">Последние коллекции</h2>
        <p v-if="!recentDecks.length" class="mt-2 text-sm text-muted">Пока нет отредактированных коллекций</p>
        <ul v-else class="mt-2 space-y-1">
          <li v-for="item in recentDecks" :key="item.id">
            <NuxtLink :to="`/decks/${item.id}`" external class="block min-h-11 truncate rounded-control px-2 py-3 text-sm text-muted hover:bg-raised hover:text-content focus-visible:outline focus-visible:outline-2 focus-visible:outline-focus">{{ item.title }}</NuxtLink>
          </li>
        </ul>
      </section>
    </template>
    <Teleport to="body">
      <div v-if="settingsOpen" class="fixed inset-0 z-50 flex items-center justify-center bg-black/70 p-4" @click.self="saveSettings()" @keydown.esc="saveSettings()">
        <form role="dialog" aria-modal="true" aria-labelledby="deck-settings-title" class="w-full max-w-md border border-divider bg-surface p-6 shadow-lg" @submit.prevent="saveSettings()">
          <h2 id="deck-settings-title" class="mb-4 text-xl font-semibold">Настройки коллекции</h2>
          <label for="settings-title" class="mb-2 block">Название коллекции</label>
          <UInput id="settings-title" v-model="settingsTitle" maxlength="200" :disabled="settingsBusy" />
          <template v-if="deck?.type === 'QUIZ' || deck?.type === 'JEOPARDY'">
            <label for="settings-game" class="mb-2 mt-4 block">Игровой режим</label>
            <USelect id="settings-game" v-model="settingsMode" :disabled="settingsBusy" :options="[{ label: 'Викторина', value: 'QUIZ' }, { label: 'Своя игра', value: 'JEOPARDY' }]" />
            <p class="mt-2 text-sm text-muted">Карточки сохраняются. Для «Своей игры» категории и стоимость задаются в этой коллекции.</p>
            <p v-if="settingsMode !== deck.type" class="mt-2 text-sm text-warning">Тип уже добавленных этапов игры не изменится. Для викторины понадобится коллекция режима «Викторина».</p>
          </template>
          <p v-if="!settingsTitle.trim()" class="mt-3 text-danger" role="alert">Введите название коллекции.</p>
          <p v-if="settingsError" class="mt-3 text-danger" role="alert">{{ settingsError }} <UButton type="button" variant="ghost" @click="saveSettings(false)">Повторить</UButton></p>
          <div class="mt-4 flex items-center gap-3"><p class="text-sm text-muted" role="status">{{ settingsError ? 'Не удалось сохранить' : !settingsTitle.trim() ? 'Название не сохранено' : settingsBusy || settingsDirty ? 'Сохраняем…' : 'Сохранено' }}</p><UButton type="submit" :disabled="settingsBusy || !settingsTitle.trim()" variant="ghost">Закрыть</UButton></div>
        </form>
      </div>
    </Teleport>
    <main class="mx-auto grid min-w-0 max-w-[880px] grid-cols-[minmax(1.25rem,max-content)_minmax(0,1fr)] gap-x-11 px-6 pb-16 pt-12">
      <DeckTitleEditor v-if="deck && canEdit" ref="titleEditor" :deck="deck" class="col-start-2" @saved="deck = $event" @sync-status="titleStatus = $event" />
      <h1 v-else-if="deck" class="col-start-2 mb-3 break-words text-3xl font-semibold text-content">{{ deck.title }}</h1>

      <div v-if="toast" class="fixed bottom-6 right-6 z-50 max-w-sm rounded-control border border-divider bg-raised p-4 text-content shadow-lg" role="alert">{{ toast }}<button type="button" class="ml-2 text-link underline" @click="toast = ''">Закрыть</button></div>

      <p v-if="failure" class="col-start-2 my-4 text-danger" role="alert"><span aria-hidden="true">⚠ </span>{{ failure }}</p>

      <section v-if="deck?.type === 'JEOPARDY'" class="col-start-2 mt-6 rounded-control bg-surface p-4" aria-label="Категории коллекции">
        <h2 class="text-xl font-semibold">Категории</h2>
        <p class="mt-2 text-sm text-muted">Создайте категории и выберите категорию у каждой карточки.</p>
        <form v-if="canEdit" class="mt-3 flex gap-2" @submit.prevent="createCategory"><UInput v-model="categoryTitle" class="flex-1" maxlength="200" placeholder="Название категории" aria-label="Название новой категории" /><UButton type="submit" :disabled="categoryBusy || !categoryTitle.trim()">Добавить</UButton></form>
        <UInput v-if="categories.length > 10" v-model="categorySearch" class="mt-3" placeholder="Поиск категории" aria-label="Поиск категории" />
        <ul class="mt-3 max-h-80 space-y-2 overflow-auto"><li v-for="category in visibleCategories" :key="category.id" class="flex items-center gap-2"><UInput :model-value="category.title" :disabled="!canEdit" :aria-label="`Название категории ${category.title}`" class="min-w-0 flex-1" @update:model-value="renameCategory(category, $event)" /><UButton v-if="canEdit" type="button" variant="ghost" :disabled="categoryBusy || categories.indexOf(category) === 0" aria-label="Переместить выше" @click="moveCategory(category, -1)">↑</UButton><UButton v-if="canEdit" type="button" variant="ghost" :disabled="categoryBusy || categories.indexOf(category) === categories.length - 1" aria-label="Переместить ниже" @click="moveCategory(category, 1)">↓</UButton><UButton v-if="canEdit" type="button" color="red" variant="ghost" :disabled="categoryBusy" :aria-label="`Удалить категорию ${category.title}`" @click="deleteCategory(category)">Удалить</UButton></li></ul>
      </section>
      <div v-if="loaded" class="col-span-full mt-6 grid grid-cols-subgrid gap-y-3">
        <p v-if="cards.length === 0" class="col-start-2 text-muted">Пока нет карточек.</p>

        <ol v-else class="col-span-full grid grid-cols-subgrid gap-y-3" role="list" aria-label="Карточки">
          <li v-for="(card, index) in cards" :id="`card-${card.id}`" :key="card.id" class="relative col-span-full grid grid-cols-subgrid items-start transition-opacity motion-reduce:transition-none" :class="{ 'opacity-40': draggingId === card.id }" @dragover="onCardDragOver(card.id, $event)" @drop="onCardDrop(card.id, $event)">
            <span
              v-if="dragOverId === card.id && draggingId && draggingId !== card.id"
              aria-hidden="true"
              class="pointer-events-none absolute left-0 right-0 z-10 h-1 rounded-full bg-link"
              :class="cards.findIndex(item => item.id === draggingId) < index ? '-bottom-2' : '-top-2'"
            />
            <div class="relative pt-[17px] text-right text-sm leading-6 tabular-nums text-muted">
              <span aria-hidden="true">{{ index + 1 }}</span>
              <button
                v-if="!isReadOnly(card)"
                type="button"
                draggable="true"
                class="absolute left-full top-2 grid h-11 w-11 cursor-grab place-items-center rounded-control hover:text-content focus-visible:outline focus-visible:outline-2 focus-visible:outline-focus active:cursor-grabbing"
                :aria-label="`Переместить карточку ${index + 1}`"
                title="Перетащите или используйте Alt и стрелки"
                aria-keyshortcuts="Alt+ArrowUp Alt+ArrowDown"
                @dragstart="onCardDragStart(card.id, $event)"
                @dragend="onCardDragEnd"
                @keydown.alt.up.prevent="index > 0 && reorderCard(index, index - 1)"
                @keydown.alt.down.prevent="index + 1 < cards.length && reorderCard(index, index + 1)"
              >
                <AppIcon name="grip" :size="14" />
              </button>
            </div>
            <CardListItem
              :card="card"
              :quiz="deck?.type === 'QUIZ' || deck?.type === 'JEOPARDY'"
              :jeopardy="deck?.type === 'JEOPARDY'"
              :categories="categories"
              :is-active="activeCardId === card.id"
              :is-read-only="isReadOnly(card)"
              :persist="persistCard"
              :register="registerCardHandle"
              @sync-status="cardStatus = $event"
              @activate="setActive"
              @remove="removeCard"
            />
          </li>
        </ol>

        <div v-if="canEdit" class="group relative col-start-2 -mx-2 flex items-start gap-1 rounded-control px-2 py-3 transition-colors hover:bg-surface/50">
          <label for="new-card-composer" class="sr-only">Новая карточка</label>
          <span class="mt-0.5 shrink-0 text-muted"><AppIcon name="plus" :size="16" /></span>
          <UTextarea
            id="new-card-composer"
            v-model="newCardDraft"
            rows="1"
            placeholder="Нажмите и пишите — Enter создаст карточку…"
            class="min-h-8 w-full resize-none bg-transparent px-1 py-1 text-[15px] leading-6 text-content placeholder:text-muted focus-visible:outline-none"
            @keydown="onNewCardKeydown"
            @blur="newCardDraft.trim() && commitNewCard()"
          />
        </div>
      </div>
    </main>
  </EditorChrome>
</template>
