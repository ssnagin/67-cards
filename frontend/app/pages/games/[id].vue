<script setup lang="ts">
import AppIcon from '~/components/base/AppIcon.vue'
import type { Card } from '~/types/content/card'
import AppHeader from '~/components/workspace/AppHeader.vue'
import GameGeneralSettings from '~/components/workspace/GameGeneralSettings.vue'
import GameEditorHeader from '~/components/workspace/game-editor/GameEditorHeader.vue'
import GameLegacyNotice from '~/components/workspace/game-editor/GameLegacyNotice.vue'
import GameStagePicker from '~/components/workspace/game-editor/GameStagePicker.vue'
import GameStageCard from '~/components/workspace/game-editor/GameStageCard.vue'
import GameStageEditor from '~/components/workspace/game-editor/GameStageEditor.vue'
import JeopardyCategoryEditor from '~/components/workspace/game-editor/stages/JeopardyCategoryEditor.vue'
import EmptyState from '~/components/ui/EmptyState.vue'
import InlineAlert from '~/components/ui/InlineAlert.vue'
import { useApi } from '~/composables/api/useApi'
import { useOpenLobby } from '~/composables/content/useOpenLobby'
import { gameError, useGameDrafts } from '~/composables/content/useGameDrafts'
import { apiEndpoints } from '~/utils/apiEndpoints'
import type { Deck } from '~/types/content/deck'
import type { GameDraft, LegacyGame, GameStage } from '~/types/content/game'
import auth from '~/middleware/auth/auth'
import { createAuctionStage, createCaseStage, createJeopardyCategory, createJeopardyStage, createMarketStage, createQuizStage, createRouletteStage, defaultDynamicBalance } from '~/utils/game-editor/stageFactories'
import { moveItem, moveItemBy } from '~/utils/game-editor/stageOrder'
import { LEGACY_EXTRA_FIELDS, LEGACY_INVALID_FORMAT, LEGACY_UNSUPPORTED_STAGE, legacyTransferBlock, legacyTransferPayload, validStages } from '~/utils/game-editor/legacyGame'
import { normalizeStageForSave } from '~/utils/game-editor/stageNormalization'
import { validateStageSettings } from '~/utils/game-editor/validation/index'
import { validateDynamicBalance, validateGeneralNumbers } from '~/utils/game-editor/gameValidation'

definePageMeta({ middleware: auth })
useHead({ title: '67 Cards — Редактор игры' })

const route = useRoute()
const openLobbyWithConfirmation = useOpenLobby()
const { legacy, legacyLoaded, error: listError, removeTransferred, storageKey } = useGameDrafts({ list: false })
let requestGeneration = 0
const serverGame = ref<GameDraft>()
const error = ref('')
const pending = ref(false)
let leavingForLobby = false
const localMode = computed(() => route.query.local === '1')
const localGame = computed(() => legacy.value.find(item => item.id === route.params.id))
const game = computed(() => localMode.value ? localGame.value : serverGame.value)
async function loadGame() {
  const generation = ++requestGeneration
  const key = storageKey.value
  const id = String(route.params.id)
  serverGame.value = undefined
  error.value = ''
  pending.value = false
  ready.value = false
  if (!key || !legacyLoaded.value) return
  if (localMode.value) { ready.value = true; return }
  pending.value = true
  try {
    const result = await api.request(apiEndpoints.events.get(id))
    if (generation === requestGeneration && key === storageKey.value) serverGame.value = result
  } catch (failure) {
    if (generation !== requestGeneration || key !== storageKey.value) return
    if ((failure as { statusCode?: number }).statusCode === 404 && legacy.value.some(item => item.id === id)) {
      leavingForLobby = true
      try { await navigateTo({ path: route.path, query: { local: '1' } }, { replace: true }) } finally { leavingForLobby = false }
    } else error.value = gameError(failure)
  } finally {
    if (generation === requestGeneration && key === storageKey.value) { pending.value = false; ready.value = true }
  }
}
function discardAndReload() {
  clearTimeout(renameTimer)
  clearTimeout(settingsTimer)
  renaming.value = false
  title.value = ''
  editingStage.value = undefined
  stageForm.value = undefined
  gameSettingsOpen.value = false
  void loadGame()
}
async function save(draft: LegacyGame & { initialBalance?: number; transition?: GameDraft['transition']; dynamicBalance?: GameDraft['dynamicBalance'] }) {
  if (!serverGame.value || pending.value || localMode.value) return false
  const generation = requestGeneration
  const key = storageKey.value
  pending.value = true
  error.value = ''
  try {
    const result = await api.request(apiEndpoints.events.save(draft.id), { body: { title: draft.title, revision: serverGame.value.revision, stages: draft.stages, initialBalance: draft.initialBalance ?? serverGame.value.initialBalance, transition: draft.transition ?? serverGame.value.transition, dynamicBalance: draft.dynamicBalance ?? serverGame.value.dynamicBalance } })
    if (generation !== requestGeneration || key !== storageKey.value) return false
    serverGame.value = result
    return true
  } catch (failure) { if (generation === requestGeneration && key === storageKey.value) error.value = gameError(failure); return false }
  finally { if (generation === requestGeneration && key === storageKey.value) pending.value = false }
}
async function transfer() {
  const source = localGame.value
  const key = storageKey.value
  if (!source || !key || pending.value) return
  const blocker = legacyTransferBlock(source)
  if (blocker) {
    error.value = blocker === 'format' ? LEGACY_INVALID_FORMAT : blocker === 'stage' ? LEGACY_UNSUPPORTED_STAGE : LEGACY_EXTRA_FIELDS
    return
  }
  const { snapshot, stages } = legacyTransferPayload(source)
  const generation = requestGeneration
  pending.value = true
  error.value = ''
  try {
    const result = await api.request(apiEndpoints.events.save(snapshot.id), { body: { title: snapshot.title, revision: 0, stages } })
    if (generation !== requestGeneration || key !== storageKey.value) return
    const returned = result.stages.map(stage => ({ id: stage.id, type: stage.type, title: stage.title, deckId: stage.deckId ?? null }))
    if (result.id !== snapshot.id || result.title !== snapshot.title || JSON.stringify(returned) !== JSON.stringify(stages)) throw new Error('mismatch')
    if (!removeTransferred(snapshot, key)) throw new Error('local changed')
    serverGame.value = result
    leavingForLobby = true
    try { await navigateTo(`/games/${result.id}`, { replace: true }) } finally { leavingForLobby = false }
  } catch (failure) {
    if (generation !== requestGeneration || key !== storageKey.value) return
    error.value = failure instanceof Error && ['mismatch', 'local changed'].includes(failure.message) ? 'Перенос не подтверждён: локальные или серверные данные отличаются. Локальная запись сохранена.' : `Перенос не выполнен. ${gameError(failure)}`
  } finally { if (generation === requestGeneration && key === storageKey.value) pending.value = false }
}
async function openLobby() {
  if (!serverGame.value || pending.value) return
  if (!await flushSettings()) return
  clearTimeout(renameTimer)
  if (renaming.value && title.value.trim() !== serverGame.value.title) {
    if (!title.value.trim()) { error.value = 'Введите название игры.'; return }
    if (!await save({ ...serverGame.value, title: title.value.trim() })) return
  }
  pending.value = true
  error.value = ''
  const generation = requestGeneration
  const key = storageKey.value
  try {
    const session = await openLobbyWithConfirmation(serverGame.value.id)
    if (session && generation === requestGeneration && key === storageKey.value) { leavingForLobby = true; await navigateTo(`/sessions/${session.id}`) }
  } catch (failure) {
    if (generation === requestGeneration && key === storageKey.value) error.value = `Не удалось открыть лобби. ${gameError(failure)} Повторное открытие того же мероприятия возвращает уже созданное лобби с прежней опубликованной версией.`
  } finally { leavingForLobby = false; if (generation === requestGeneration && key === storageKey.value) pending.value = false }
}
const ready = ref(false)
const renaming = ref(false)
const title = ref('')
let renameTimer: ReturnType<typeof setTimeout> | undefined
const adding = ref(false)
const api = useApi()
const collections = ref<Deck[]>([])
const loadingCollections = ref(false)
const loadedCollections = ref(false)
const collectionsError = ref('')
const editingStage = ref<string>()
const stageForm = ref<GameStage>()
const stageToRemove = ref<GameStage>()
const gameSettingsOpen = ref(false)
const initialBalance = ref(0)
const transitionEnabled = ref(false)
const transitionDelay = ref(10)
const dynamicBalance = ref(defaultDynamicBalance())
let settingsTimer: ReturnType<typeof setTimeout> | undefined
const gameSettingsDirty = computed(() => gameSettingsOpen.value && !!serverGame.value && (initialBalance.value !== serverGame.value.initialBalance || transitionEnabled.value !== (serverGame.value.transition?.enabled ?? false) || transitionDelay.value !== (serverGame.value.transition?.delay ?? 10) || JSON.stringify(dynamicBalance.value) !== JSON.stringify(serverGame.value.dynamicBalance ?? defaultDynamicBalance())))
function showGameSettings() {
  if (!serverGame.value) return
  if (gameSettingsDirty.value) { error.value = 'Сначала сохраните общие настройки.'; return }
  if (stageDirty.value) { error.value = 'Сначала сохраните настройки этапа.'; return }
  initialBalance.value = serverGame.value.initialBalance
  transitionEnabled.value = serverGame.value.transition?.enabled ?? false
  transitionDelay.value = serverGame.value.transition?.delay ?? 10
  dynamicBalance.value = JSON.parse(JSON.stringify(serverGame.value.dynamicBalance ?? defaultDynamicBalance()))
  gameSettingsOpen.value = !gameSettingsOpen.value
}
async function saveGameSettings(close = true) {
  if (!serverGame.value || pending.value) return
  const numbers = validateGeneralNumbers(initialBalance.value, transitionDelay.value)
  if (!numbers.valid) { if (close) error.value = numbers.issues[0]!.message; return }
  const d = dynamicBalance.value
  const balance = validateDynamicBalance(d)
  if (!balance.valid) { if (close) error.value = balance.issues[0]!.message; return }
  if (await save({ ...serverGame.value, dynamicBalance: JSON.parse(JSON.stringify(d)), initialBalance: initialBalance.value, transition: { enabled: transitionEnabled.value, delay: transitionDelay.value } }) && close) gameSettingsOpen.value = false
}
const stageDirty = computed(() => {
  if (!stageForm.value) return false
  const saved = serverGame.value?.stages.find(stage => stage.id === stageForm.value?.id)
  return !!saved && JSON.stringify(saved) !== JSON.stringify(stageForm.value)
})
const dragging = ref<string>()
const dropTarget = ref<string>()
const stages = computed(() => validStages(game.value?.stages) ? game.value.stages : [])
const availableCollections = computed(() => {
  const selectedIds = new Set(stages.value.map(stage => stage.deckId))
  return collections.value.filter(deck => !selectedIds.has(deck.id))
})
const collectionsById = computed(() => new Map(collections.value.map(deck => [deck.id, deck])))
const deckStatuses = ref<Record<string, 'checking' | 'available' | 'unavailable' | 'unknown'>>({})
let deckCheckGeneration = 0
// Список автора не включает чужие публичные коллекции; доступ проверяем отдельно.
watch([() => game.value?.stages, storageKey], async () => {
  const generation = ++deckCheckGeneration
  const key = storageKey.value
  const ids = [...new Set(stages.value.map(stage => stage.deckId).filter((id): id is string => !!id))]
  deckStatuses.value = Object.fromEntries(ids.map(id => [id, 'checking']))
  await Promise.all(ids.map(async id => {
    try {
      const deck = await api.request(apiEndpoints.decks.get(id))
      if (generation === deckCheckGeneration && key === storageKey.value) deckStatuses.value[id] = deck.type === 'QUIZ' ? 'available' : 'unavailable'
    } catch (failure) {
      if (generation === deckCheckGeneration && key === storageKey.value) {
        const status = (failure as { statusCode?: number }).statusCode
        deckStatuses.value[id] = status === 403 || status === 404 ? 'unavailable' : 'unknown'
      }
    }
  }))
}, { immediate: true })

async function changeCollection(stageId: string, deckId: string) {
  if (!game.value) return
  if (!deckId) return
  await save({ ...game.value, stages: game.value.stages.map(stage => stage.id === stageId ? { ...stage, deckId } : stage) })
  const updated = serverGame.value?.stages.find(stage => stage.id === stageId)
  if (updated && editingStage.value === stageId) stageForm.value = JSON.parse(JSON.stringify(updated)) as GameStage
}

onMounted(() => {
  watch([() => route.params.id, storageKey], () => {
    clearTimeout(settingsTimer)
    renaming.value = false
    title.value = ''
    adding.value = false
    editingStage.value = undefined
    stageForm.value = undefined
    gameSettingsOpen.value = false
    initialBalance.value = 0
    endDrag()
  }, { flush: 'sync' })
  watch([() => route.fullPath, storageKey, legacyLoaded], () => { void loadGame() }, { immediate: true, flush: 'sync' })
  watch(storageKey, () => { collections.value = []; loadedCollections.value = false; loadingCollections.value = false; void loadCollections() }, { immediate: true, flush: 'sync' })
})

async function loadCollections() {
  if (loadingCollections.value || !storageKey.value) return
  const key = storageKey.value
  loadingCollections.value = true
  collectionsError.value = ''
  try {
    const all: Deck[] = []
    let pageNumber = 0
    let totalPages: number
    do {
      const page = await api.request(apiEndpoints.decks.list, {
        query: { page: pageNumber, size: 100, sort: ['title,asc', 'id,asc'] },
      })
      all.push(...page.content.filter(deck => deck.type === 'QUIZ' || deck.type === 'JEOPARDY'))
      totalPages = page.totalPages
      pageNumber++
    } while (pageNumber < totalPages)
    if (key !== storageKey.value) return
    collections.value = [...new Map(all.map(deck => [deck.id, deck])).values()]
    loadedCollections.value = true
  } catch {
    if (key === storageKey.value) collectionsError.value = 'Не удалось загрузить коллекции.'
  } finally {
    if (key === storageKey.value) loadingCollections.value = false
  }
}

function toggleCollections() {
  adding.value = !adding.value
  if (adding.value) void loadCollections()
}

async function renameGame() {
  if (!game.value || !title.value.trim()) return
  clearTimeout(renameTimer)
  if (title.value.trim() === game.value.title) { renaming.value = false; return }
  if (await save({ ...game.value, title: title.value.trim() })) renaming.value = false
}
async function toggleRename() {
  if (!game.value) return
  if (renaming.value) { await renameGame(); return }
  title.value = game.value.title
  renaming.value = true
}
function scheduleRename() {
  clearTimeout(renameTimer)
  renameTimer = setTimeout(() => {
    if (serverGame.value && title.value.trim() && title.value.trim() !== serverGame.value.title && !pending.value) {
      void save({ ...serverGame.value, title: title.value.trim() })
    }
  }, 700)
}
watch(pending, (busy) => {
  if (!busy && renaming.value && serverGame.value && title.value.trim() && title.value.trim() !== serverGame.value.title && !error.value) scheduleRename()
  if (!busy && !error.value) scheduleSettingsSave()
})
function scheduleSettingsSave() {
  clearTimeout(settingsTimer)
  if (pending.value) return
  settingsTimer = setTimeout(() => {
    if (pending.value) return
    if (stageDirty.value) void saveStageSettings(false)
    else if (gameSettingsDirty.value) void saveGameSettings(false)
  }, 900)
}
watch(stageForm, () => {
  // Новая правка формы снимает прошлую ошибку валидации/сохранения и запускает повторное автосохранение.
  if (error.value && stageDirty.value) error.value = ''
  scheduleSettingsSave()
}, { deep: true })
watch(initialBalance, scheduleSettingsSave)
watch([transitionEnabled, transitionDelay], scheduleSettingsSave)
watch(dynamicBalance, scheduleSettingsSave, { deep: true })
function warnUnsaved(event: BeforeUnloadEvent) {
  if (pending.value || stageDirty.value || gameSettingsDirty.value || (renaming.value && serverGame.value && title.value.trim() !== serverGame.value.title)) {
    event.preventDefault()
    event.returnValue = ''
  }
}
onMounted(() => window.addEventListener('beforeunload', warnUnsaved))
onBeforeUnmount(() => window.removeEventListener('beforeunload', warnUnsaved))
onBeforeUnmount(() => { clearTimeout(renameTimer); clearTimeout(settingsTimer) })
async function guardUnsaved() {
  if (leavingForLobby) return
  clearTimeout(renameTimer)
  clearTimeout(settingsTimer)
  if (pending.value) return false
  if (!await flushSettings()) return false
  if (renaming.value && serverGame.value && title.value.trim() !== serverGame.value.title) {
    if (!title.value.trim()) { error.value = 'Введите название игры перед выходом.'; return false }
    return await save({ ...serverGame.value, title: title.value.trim() })
  }
}
async function flushSettings() {
  clearTimeout(settingsTimer)
  if (stageDirty.value) await saveStageSettings(false)
  if (!stageDirty.value && gameSettingsDirty.value) await saveGameSettings(false)
  if (stageDirty.value || gameSettingsDirty.value) {
    if (!error.value) error.value = 'Проверьте и сохраните настройки игры и этапа.'
    return false
  }
  return true
}
onBeforeRouteLeave(guardUnsaved)
onBeforeRouteUpdate(guardUnsaved)

async function addCollection(deckId: string) {
  const deck = availableCollections.value.find(item => item.id === deckId)
  if (!game.value || !deck || pending.value || categoryLoading.value || loadingCollections.value || collectionsError.value) return
  const stage = deck.type === 'JEOPARDY' ? createJeopardyStage(deck) : createQuizStage(deck)
  if (await save({ ...game.value, stages: [...game.value.stages, stage] })) adding.value = false
}

const categoryDeck = ref('')
const categoryPickerOpen = ref(false)
const categorySearch = ref('')
const categoryCards = ref<Record<string, Card[]>>({})
const categoryCardErrors = ref<Record<string, boolean>>({})
let categoryCardsGeneration = 0
watch(() => stageForm.value?.jeopardy?.categories.map(category => category.deckId).join('|'), async () => {
  const generation = ++categoryCardsGeneration
  const ids = [...new Set(stageForm.value?.jeopardy?.categories.map(category => category.deckId) ?? [])]
  categoryCards.value = {}
  categoryCardErrors.value = {}
  await Promise.all(ids.map(async deckId => {
    try {
      const cards = await api.request(apiEndpoints.cards(deckId).list)
      if (generation === categoryCardsGeneration) categoryCards.value = { ...categoryCards.value, [deckId]: cards }
    } catch { if (generation === categoryCardsGeneration) categoryCardErrors.value = { ...categoryCardErrors.value, [deckId]: true } }
  }))
}, { immediate: true })

const categoryLoading = ref(false)
function moveCategory(index: number, direction: number) {
  const form = stageForm.value
  if (!form?.jeopardy) return
  form.jeopardy.categories = moveItemBy(form.jeopardy.categories, index, direction)
}
function removeCategory(index: number) {
  stageForm.value?.jeopardy?.categories.splice(index, 1)
}
async function addCategory() {
  if (!stageForm.value?.jeopardy || !categoryDeck.value || categoryLoading.value) return
  const deckId = categoryDeck.value
  const stageId = stageForm.value.id
  categoryLoading.value = true
  try {
    const cards = await api.request(apiEndpoints.cards(deckId).list)
    if (stageForm.value?.id !== stageId || !stageForm.value.jeopardy) return
    if (!cards.length) { error.value = 'В коллекции нет карточек.'; return }
    const deck = collectionsById.value.get(deckId)
    stageForm.value.jeopardy.categories.push(createJeopardyCategory({ id: deckId, title: deck?.title ?? 'Категория' }, cards))
    categoryDeck.value = ''
  } catch { error.value = 'Не удалось загрузить карточки категории. Проверьте доступ и повторите.' }
  finally { categoryLoading.value = false }
}
async function addMarket() {
  if (!game.value) return
  const stage = createMarketStage()
  if (await save({ ...game.value, stages: [...game.value.stages, stage] })) {
    const saved = serverGame.value?.stages.find(item => item.id === stage.id)
    if (saved) { editingStage.value = stage.id; stageForm.value = JSON.parse(JSON.stringify(saved)) as GameStage }
  }
}

async function addRoulette() {
  if (!game.value) return
  const stage = createRouletteStage()
  if (await save({ ...game.value, stages: [...game.value.stages, stage] })) { const saved = serverGame.value?.stages.find(item => item.id === stage.id); if (saved) { editingStage.value = stage.id; stageForm.value = JSON.parse(JSON.stringify(saved)) as GameStage } }
}
// Default case set: fixed points and per-player percent ranges cover both effect kinds.
async function addCase() {
  if (!game.value || stageDirty.value) return
  const stage = createCaseStage()
  if (await save({ ...game.value, stages: [...game.value.stages, stage] })) {
    const saved = serverGame.value?.stages.find(item => item.id === stage.id)
    if (saved) { editingStage.value = stage.id; stageForm.value = JSON.parse(JSON.stringify(saved)) as GameStage }
  }
}
async function addAuction() {
  if (!game.value || stageDirty.value) return
  const stage = createAuctionStage()
  if (await save({ ...game.value, stages: [...game.value.stages, stage] })) {
    const saved = serverGame.value?.stages.find(item => item.id === stage.id)
    if (saved) { editingStage.value = stage.id; stageForm.value = JSON.parse(JSON.stringify(saved)) as GameStage }
  }
}
function editStage(stage: GameStage) {
  if (stageDirty.value) { error.value = 'Сначала сохраните настройки этапа.'; return }
  if (editingStage.value === stage.id) { editingStage.value = undefined; stageForm.value = undefined; return }
  editingStage.value = stage.id
  if (stage.type === 'JEOPARDY') void loadCollections()
  stageForm.value = JSON.parse(JSON.stringify(stage)) as GameStage
}
// Действия над состоянием редактирования вынесены в функции, чтобы шаблон оставался компактным.
function resetStageForm(stage: GameStage) {
  stageForm.value = JSON.parse(JSON.stringify(stage)) as GameStage
}
function closeStageSettings() {
  editingStage.value = undefined
  stageForm.value = undefined
}
function requestRemoveStage(stage: GameStage) {
  stageToRemove.value = stage
}
function cancelRemoveStage() {
  stageToRemove.value = undefined
}
function closeGameSettings() {
  gameSettingsOpen.value = false
}
function cancelRename() {
  renaming.value = false
}
function resetGameSettings() {
  const game = serverGame.value
  if (!game) return
  initialBalance.value = game.initialBalance
  transitionEnabled.value = game.transition?.enabled ?? false
  transitionDelay.value = game.transition?.delay ?? 10
  dynamicBalance.value = JSON.parse(JSON.stringify(game.dynamicBalance ?? defaultDynamicBalance()))
}
function openCategoryPicker() {
  categoryPickerOpen.value = true
}
function chooseCategoryDeck(deckId: string) {
  categoryDeck.value = deckId
  categoryPickerOpen.value = false
}
async function saveStageSettings(close = true): Promise<boolean> {
  if (!game.value || !stageForm.value) return false
  const form = normalizeStageForSave(stageForm.value)
  const issues = validateStageSettings(form)
  // Ошибки валидации показываем и при автосохранении, иначе форма навсегда остаётся «грязной».
  if (issues.length) { error.value = issues[0]!.message; return false }
  if (await save({ ...game.value, stages: game.value.stages.map(stage => stage.id === form.id ? form : stage) })) {
    const saved = serverGame.value?.stages.find(stage => stage.id === form.id)
    if (close) { stageForm.value = undefined; editingStage.value = undefined }
    else if (saved) stageForm.value = JSON.parse(JSON.stringify(saved)) as GameStage
    return true
  }
  return false
}

async function removeStage(id: string) {
  if (!game.value || pending.value) return
  // Удаляемый этап можно не сохранять: его несохранённые правки отбрасываются вместе с ним.
  if (stageDirty.value && stageForm.value?.id !== id) {
    if (!(await saveStageSettings(false)) || stageDirty.value) return
  }
  if (stageForm.value?.id === id) {
    editingStage.value = undefined
    stageForm.value = undefined
  }
  if (await save({ ...game.value, stages: game.value.stages.filter(stage => stage.id !== id) })) {
    editingStage.value = undefined
    stageForm.value = undefined
    stageToRemove.value = undefined
  }
}

function moveStage(id: string, targetId?: string) {
  if (!game.value || !targetId || id === targetId) return
  const from = game.value.stages.findIndex(stage => stage.id === id)
  const to = game.value.stages.findIndex(stage => stage.id === targetId)
  if (from < 0 || to < 0) return
  void save({ ...game.value, stages: moveItem(game.value.stages, from, to) })
}

function startDrag(id: string, event: DragEvent) {
  if (pending.value || localMode.value || stageDirty.value) { event.preventDefault(); return }
  dragging.value = id
  if (event.dataTransfer) {
    event.dataTransfer.setData('text/plain', id)
    event.dataTransfer.effectAllowed = 'move'
    const row = (event.currentTarget as HTMLElement).closest('li')
    if (row) event.dataTransfer.setDragImage(row, 20, 20)
  }
}

function dragOver(id: string, event: DragEvent) {
  if (!dragging.value) return
  event.preventDefault()
  dropTarget.value = dragging.value === id ? undefined : id
}

function endDrag() {
  dragging.value = undefined
  dropTarget.value = undefined
}

function drop(id: string, event: DragEvent) {
  if (!dragging.value) return
  event.preventDefault()
  moveStage(dragging.value, id)
  endDrag()
}

const saveStatus = computed(() => {
  if (localMode.value) return { text: 'Локальный черновик — доступен только в этом браузере', tone: 'warning' as const }
  if (pending.value) return { text: 'Сохраняем изменения…', tone: 'info' as const }
  if (stageDirty.value || gameSettingsDirty.value || (renaming.value && serverGame.value && title.value.trim() !== serverGame.value.title)) return { text: 'Есть несохранённые изменения', tone: 'warning' as const }
  if (error.value) return { text: 'Ошибка сохранения', tone: 'error' as const }
  return { text: 'Все изменения сохранены', tone: 'success' as const }
})
</script>

<template>
  <div class="min-h-dvh">
    <AppHeader />

    <main class="mx-auto w-full max-w-5xl px-4 pb-20 pt-6 sm:px-8">
      <NuxtLink to="/games" class="icon-btn" aria-label="Вернуться к моим играм" title="Мои игры">
        <AppIcon name="arrow-left" :size="16" />
      </NuxtLink>

      <div v-if="error || listError" class="mt-4">
        <InlineAlert tone="error" :title="localMode ? 'Ошибка локального черновика' : 'Не удалось сохранить или загрузить игру'">
          <div class="flex flex-wrap items-center gap-2">
            <span>{{ error || listError }}</span>
            <button v-if="error && !localMode" type="button" class="btn-secondary !min-h-9 !px-3 !py-1.5" :disabled="pending" @click="discardAndReload">Отбросить изменения и обновить</button>
          </div>
        </InlineAlert>
      </div>

      <p v-if="pending && !game" class="mt-8 flex items-center gap-2 text-muted" role="status">Загружаем игру…</p>

      <EmptyState
        v-if="ready && !game && !pending && !error"
        class="mt-8"
        title="Черновик игры не найден"
        text="Возможно, игра была удалена или ссылка устарела. Вернитесь к списку игр и попробуйте открыть её заново."
        icon="help"
      >
        <NuxtLink to="/games" class="btn-primary">К списку игр</NuxtLink>
      </EmptyState>

      <section v-if="game" class="mt-4" aria-labelledby="game-title">
        <!-- Шапка игры -->
        <GameEditorHeader
          v-model:title="title"
          :game-title="game.title"
          :local-mode="localMode"
          :renaming="renaming"
          :pending="pending"
          :game-settings-open="gameSettingsOpen"
          :save-status="saveStatus"
          :stage-count="stages.length"
          @title-input="scheduleRename"
          @rename="renameGame"
          @cancel-rename="cancelRename"
          @toggle-rename="toggleRename"
          @toggle-settings="showGameSettings"
          @play="openLobby"
        >
          <template #notice>
            <GameLegacyNotice
              v-if="localMode"
              :local-game="localGame"
              :pending="pending"
              :loading-collections="loadingCollections"
              @transfer="transfer"
            />
          </template>
        </GameEditorHeader>

        <!-- Общие настройки -->
        <GameGeneralSettings
          v-if="gameSettingsOpen"
          v-model:initial-balance="initialBalance"
          v-model:transition-enabled="transitionEnabled"
          v-model:transition-delay="transitionDelay"
          v-model:dynamic-balance="dynamicBalance"
          :pending="pending"
          :dirty="gameSettingsDirty"
          class="retro-panel mt-4"
          @close="closeGameSettings"
          @reset="resetGameSettings"
          @save="saveGameSettings()"
        />

        <!-- Этапы -->
        <div class="mt-8 flex flex-wrap items-end justify-between gap-3">
          <div>
            <h2 class="heading-display mt-1 text-2xl">Этапы игры</h2>
          </div>
        </div>

        <fieldset :disabled="pending || localMode" class="mt-4 min-w-0">
          <ol class="space-y-3">
            <li class="flex items-center gap-3 rounded-control border-2 border-dashed border-divider bg-surface px-4 py-3 text-sm font-semibold text-muted">
              <span class="grid h-9 w-9 shrink-0 place-items-center rounded-lg bg-raised text-navy-600" aria-hidden="true"><AppIcon name="user" :size="16" /></span>
              <span>Лобби</span>
              <span class="text-xs font-normal" />
            </li>

            <GameStageCard
              v-for="(stage, index) in stages"
              :key="stage.id"
              :stage="stage"
              :index="index"
              :total="stages.length"
              :pending="pending"
              :stage-dirty="stageDirty"
              :dragging="dragging === stage.id"
              :drop-target="dropTarget === stage.id"
              :removing="stageToRemove?.id === stage.id"
              :collections-by-id="collectionsById"
              :deck-statuses="deckStatuses"
              @move-up="moveStage(stage.id, stages[index - 1]?.id)"
              @move-down="moveStage(stage.id, stages[index + 1]?.id)"
              @start-drag="startDrag(stage.id, $event)"
              @drag-end="endDrag"
              @drag-over="dragOver(stage.id, $event)"
              @drop="drop(stage.id, $event)"
              @edit="editStage(stage)"
              @request-remove="requestRemoveStage(stage)"
              @cancel-remove="cancelRemoveStage"
              @confirm-remove="removeStage(stage.id)"
            >
              <GameStageEditor
                v-if="editingStage === stage.id && stageForm"
                v-model:stage-form="stageForm"
                :stage="stage"
                :local-mode="localMode"
                :pending="pending"
                :stage-dirty="stageDirty"
                :collections="collections"
                :collections-by-id="collectionsById"
                :deck-statuses="deckStatuses"
                :loading-collections="loadingCollections"
                :collections-error="collectionsError"
                :error="error"
                :event-id="String(route.params.id)"
                @change-collection="changeCollection"
                @save="saveStageSettings()"
                @reset="resetStageForm"
                @close="closeStageSettings"
                @remove="requestRemoveStage"
              >
                <template #jeopardy-extra>
                  <JeopardyCategoryEditor
                    v-if="stageForm && !stageForm.deckId"
                    v-model:category-deck="categoryDeck"
                    v-model:category-picker-open="categoryPickerOpen"
                    v-model:category-search="categorySearch"
                    :categories="stageForm.jeopardy?.categories ?? []"
                    :collections="collections"
                    :collections-by-id="collectionsById"
                    :collections-error="collectionsError"
                    :category-cards="categoryCards"
                    :category-card-errors="categoryCardErrors"
                    :category-loading="categoryLoading"
                    :loading-collections="loadingCollections"
                    @load-collections="loadCollections"
                    @move="moveCategory"
                    @add="addCategory"
                    @open-picker="openCategoryPicker"
                    @choose="chooseCategoryDeck"
                    @remove="removeCategory"
                  />
                </template>
              </GameStageEditor>
            </GameStageCard>

            <li class="flex items-center gap-3 rounded-control border-2 border-dashed border-divider bg-surface px-4 py-3 text-sm font-semibold text-muted">
              <span class="grid h-9 w-9 shrink-0 place-items-center rounded-lg bg-raised text-teal-700" aria-hidden="true"><AppIcon name="list" :size="16" /></span>
              <span>Результаты</span>
              <span class="text-xs font-normal" />
            </li>
          </ol>
        </fieldset>

        <!-- Добавление этапа -->
        <GameStagePicker
          v-if="!localMode"
          :adding="adding"
          :pending="pending"
          :stage-dirty="stageDirty"
          :loading-collections="loadingCollections"
          :collections="collections"
          :available-collections="availableCollections"
          :collections-error="collectionsError"
          :category-loading="categoryLoading"
          @toggle-collections="toggleCollections"
          @load-collections="loadCollections"
          @add-collection="addCollection"
          @add-market="addMarket"
          @add-auction="addAuction"
          @add-roulette="addRoulette"
          @add-case="addCase"
        />
      </section>
    </main>
  </div>
</template>
