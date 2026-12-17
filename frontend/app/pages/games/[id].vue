<script setup lang="ts">
import AppIcon from '~/components/base/AppIcon.vue'
import BlocksView from '~/components/content/BlocksView.vue'
import { cardToDoc, splitDoc } from '~/utils/content/richText'
import type { Card, ContentBlock } from '~/types/content/card'
import MediaUpload from '~/components/content/MediaUpload.vue'
import MarketVideoUpload from '~/components/content/MarketVideoUpload.vue'
import AppHeader from '~/components/workspace/AppHeader.vue'
import ConfirmInline from '~/components/ui/ConfirmInline.vue'
import EmptyState from '~/components/ui/EmptyState.vue'
import InlineAlert from '~/components/ui/InlineAlert.vue'
import StatusBadge from '~/components/ui/StatusBadge.vue'
import { useApi } from '~/composables/api/useApi'
import { useOpenLobby } from '~/composables/content/useOpenLobby'
import { gameError, useGameDrafts } from '~/composables/content/useGameDrafts'
import { apiEndpoints } from '~/utils/apiEndpoints'
import type { Deck } from '~/types/content/deck'
import type { GameDraft, LegacyGame, GameStage } from '~/types/content/game'
import auth from '~/middleware/auth/auth'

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
const validStages = (value: unknown): value is LegacyGame['stages'] => Array.isArray(value) && value.every(stage => stage && typeof stage === 'object' && typeof stage.id === 'string' && typeof stage.type === 'string' && typeof stage.title === 'string' && (stage.deckId == null || typeof stage.deckId === 'string'))
const validLocal = computed(() => !localGame.value || (typeof localGame.value.title === 'string' && validStages(localGame.value.stages)))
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
  if (!validLocal.value) { error.value = 'Перенос заблокирован: данные черновика имеют неверный формат. Данные сохранены в браузере.'; return }
  if (source.stages.some(stage => stage.type !== 'QUIZ' && stage.type !== 'Викторина')) { error.value = 'Перенос заблокирован: в черновике есть нестандартный этап.'; return }
  const extraFields = Object.keys(source).some(field => !['id', 'title', 'updatedAt', 'stages'].includes(field)) || source.stages.some(stage => Object.keys(stage).some(field => !['id', 'type', 'title', 'deckId'].includes(field)))
  if (extraFields) { error.value = 'Перенос заблокирован: в черновике есть дополнительные данные, которые сервер пока не поддерживает.'; return }
  const snapshot = JSON.parse(JSON.stringify(source)) as LegacyGame
  const stages = snapshot.stages.map(stage => ({ id: stage.id, type: stage.type === 'Викторина' ? 'QUIZ' : stage.type, title: stage.title, deckId: stage.deckId ?? null }))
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
const defaultDynamicBalance = () => ({ enabled: false, leaderPenalties: [15, 10, 5], trailingBonuses: [50, 25, 15], reductionEnabled: false, leadThresholdPercent: null as number | null, reductionFaces: 1 })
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
  if (!serverGame.value || pending.value || !Number.isInteger(initialBalance.value) || initialBalance.value < 0 || initialBalance.value > 1000000 || !Number.isInteger(transitionDelay.value) || transitionDelay.value < 3 || transitionDelay.value > 120) { if (close) error.value = 'Проверьте баланс и задержку от 3 до 120 секунд.'; return }
  const d = dynamicBalance.value
  if ([...d.leaderPenalties, ...d.trailingBonuses].some(value => !Number.isInteger(value) || value < 0 || value > 100) || (d.reductionEnabled && (d.leadThresholdPercent === null || !Number.isInteger(d.leadThresholdPercent) || d.leadThresholdPercent < 0 || d.leadThresholdPercent > 1000000000)) || !Number.isInteger(d.reductionFaces) || d.reductionFaces < 1 || d.reductionFaces > 6) { if (close) error.value = 'Проверьте проценты, порог отрыва и число граней.'; return }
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
  let stage: GameStage
  if (deck.type === 'JEOPARDY') {
    stage = { id: crypto.randomUUID(), type: 'JEOPARDY', title: deck.title, deckId, jeopardy: { seconds: 30, wrongPenalty: null, selectionMode: 'HOST', voteCloseMode: 'ALL', categories: [] } }
  } else stage = { id: crypto.randomUUID(), type: 'QUIZ', title: deck.title, deckId, quiz: { seconds: 30, points: 500, speedBonus: 200, wrongPenalty: 0 } }
  if (await save({ ...game.value, stages: [...game.value.stages, stage] })) adding.value = false
}

const categoryDeck = ref('')
const categoryPickerOpen = ref(false)
const categorySearch = ref('')
const matchedCategoryDecks = computed(() => {
  const query = categorySearch.value.trim().toLocaleLowerCase('ru')
  return collections.value.filter(deck => deck.type === 'JEOPARDY' && deck.title.toLocaleLowerCase('ru').includes(query)).slice(0, 50)
})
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
function categoryQuestion(deckId: string, cardId: string): ContentBlock[] | null {
  const card = categoryCards.value[deckId]?.find(item => item.id === cardId)
  if (!card) return null
  // Ambiguous legacy dividers can contain the answer in front; do not render them as a question.
  const front = card.front?.blocks ?? []
  if (front.some(block => block.type === 'text' && /->|→|\u2063/.test(block.content ?? ''))) return null
  try { return [{ type: 'richText', data: { doc: splitDoc(cardToDoc(card)).question } }] }
  catch { return null }
}

const categoryLoading = ref(false)
function moveCategory(index: number, direction: number) {
  const list = stageForm.value?.jeopardy?.categories
  if (!list || index + direction < 0 || index + direction >= list.length) return
  const item = list.splice(index, 1)[0]
  if (item) list.splice(index + direction, 0, item)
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
    stageForm.value.jeopardy.categories.push({ id: crypto.randomUUID(), title: collectionsById.value.get(deckId)?.title ?? 'Категория', deckId, prices: cards.map((card, index) => ({ cardId: card.id, points: Math.min((index + 1) * 100, 1000000) })) })
    categoryDeck.value = ''
  } catch { error.value = 'Не удалось загрузить карточки категории. Проверьте доступ и повторите.' }
  finally { categoryLoading.value = false }
}
async function addMarket() {
  if (!game.value) return
  const stage: GameStage = { id: crypto.randomUUID(), type: 'MARKET', title: 'Рынок прогнозов', market: { question: '', outcomeA: 'Да', outcomeB: 'Нет', seconds: 60, minBet: 0, maxBet: 1000, allowChange: false, showPool: true, noWinners: 'NONE', noWinnersAmount: 0, noBets: 'NONE', noBetsAmount: 0, presetOutcome: null } }
  if (await save({ ...game.value, stages: [...game.value.stages, stage] })) {
    const saved = serverGame.value?.stages.find(item => item.id === stage.id)
    if (saved) { editingStage.value = stage.id; stageForm.value = JSON.parse(JSON.stringify(saved)) as GameStage }
  }
}

async function addRoulette() {
  if (!game.value) return
  const stage: GameStage = { id: crypto.randomUUID(), type: 'ROULETTE', title: 'Рулетка', roulette: { seconds: 30, minBet: 1, maxBet: 1000, weights: Array(37).fill(1), multipliers: [36, 2, 2, 2, 2] } }
  if (await save({ ...game.value, stages: [...game.value.stages, stage] })) { const saved = serverGame.value?.stages.find(item => item.id === stage.id); if (saved) { editingStage.value = stage.id; stageForm.value = JSON.parse(JSON.stringify(saved)) as GameStage } }
}
// Default case set: fixed points and per-player percent ranges cover both effect kinds.
async function addCase() {
  if (!game.value || stageDirty.value) return
  const stage: GameStage = {
    id: crypto.randomUUID(), type: 'CASE', title: 'Кейс',
    caseSettings: {
      launchMode: 'AUTO',
      sectors: [
        { id: crypto.randomUUID(), title: 'Небольшой плюс', weight: 30, kind: 'POINTS', amount: 500, minPercent: null, maxPercent: null },
        { id: crypto.randomUUID(), title: 'Потеря', weight: 20, kind: 'POINTS', amount: -300, minPercent: null, maxPercent: null },
        { id: crypto.randomUUID(), title: 'Крупный выигрыш', weight: 10, kind: 'POINTS', amount: 1000, minPercent: null, maxPercent: null },
        { id: crypto.randomUUID(), title: 'Удача в процентах', weight: 20, kind: 'PERCENT', amount: null, minPercent: 10, maxPercent: 30 },
        { id: crypto.randomUUID(), title: 'Риск в процентах', weight: 15, kind: 'PERCENT', amount: null, minPercent: -20, maxPercent: -5 },
        { id: crypto.randomUUID(), title: 'Без изменений', weight: 5, kind: 'POINTS', amount: 0, minPercent: null, maxPercent: null },
      ],
    },
  }
  if (await save({ ...game.value, stages: [...game.value.stages, stage] })) {
    const saved = serverGame.value?.stages.find(item => item.id === stage.id)
    if (saved) { editingStage.value = stage.id; stageForm.value = JSON.parse(JSON.stringify(saved)) as GameStage }
  }
}
function addCaseSector() {
  stageForm.value?.caseSettings?.sectors.push({ id: crypto.randomUUID(), title: '', weight: 10, kind: 'POINTS', amount: 100, minPercent: null, maxPercent: null })
}
function changeCaseKind(sector: NonNullable<NonNullable<GameStage['caseSettings']>['sectors']>[number], kind: string) {
  if (kind !== 'POINTS' && kind !== 'PERCENT') return
  sector.kind = kind
  if (kind === 'POINTS') { sector.amount ??= 100; sector.minPercent = null; sector.maxPercent = null }
  else { sector.amount = null; sector.minPercent ??= 10; sector.maxPercent ??= 30 }
}
type CaseSectorForm = NonNullable<NonNullable<GameStage['caseSettings']>['sectors']>[number]
function setCaseNumber(sector: CaseSectorForm, field: 'amount' | 'minPercent' | 'maxPercent', value: string | number) {
  const parsed = typeof value === 'number' ? value : Number(value)
  sector[field] = Number.isFinite(parsed) ? parsed : 0
}
function moveCaseSector(index: number, direction: number) {
  const list = stageForm.value?.caseSettings?.sectors
  if (!list || index + direction < 0 || index + direction >= list.length) return
  const item = list.splice(index, 1)[0]
  if (item) list.splice(index + direction, 0, item)
}
async function addAuction() {
  if (!game.value || stageDirty.value) return
  const stage: GameStage = { id: crypto.randomUUID(), type: 'AUCTION', title: 'Аукцион', auction: { seconds: 60, minimumStep: 10, extensionSeconds: 0, closeMode: 'TIMED', stepType: 'LINEAR', disputeMethod: 'HIGHEST_BID', noBidAction: 'SKIP', lots: [] } }
  if (await save({ ...game.value, stages: [...game.value.stages, stage] })) {
    const saved = serverGame.value?.stages.find(item => item.id === stage.id)
    if (saved) { editingStage.value = stage.id; stageForm.value = JSON.parse(JSON.stringify(saved)) as GameStage }
  }
}
function addAuctionLot() {
  stageForm.value?.auction?.lots.push({ id: crypto.randomUUID(), title: '', description: '', reward: '', startPrice: 100, imageId: null })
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
  const form = stageForm.value
  // maxBet скрыт из формы (ставка ограничена балансом игрока), но схема хранит его для совместимости.
  if (form.market) form.market.maxBet = Math.max(form.market.maxBet ?? 0, form.market.minBet ?? 0)
  if (form.roulette) form.roulette.maxBet = Math.max(form.roulette.maxBet ?? 0, form.roulette.minBet ?? 0)
  const numeric = form.quiz ? [form.quiz.seconds, form.quiz.points, form.quiz.speedBonus, form.quiz.wrongPenalty] : form.market ? [form.market.seconds, form.market.minBet, form.market.maxBet, form.market.noWinnersAmount, form.market.noBetsAmount] : []
  // Ошибки валидации показываем и при автосохранении, иначе форма навсегда остаётся «грязной».
  if (form.roulette && (!Number.isInteger(form.roulette.seconds) || form.roulette.seconds < 1 || form.roulette.seconds > 3600 || !Number.isInteger(form.roulette.minBet) || !Number.isInteger(form.roulette.maxBet) || form.roulette.minBet < 1 || form.roulette.maxBet > 1000000 || form.roulette.maxBet < form.roulette.minBet || form.roulette.weights.length !== 37 || form.roulette.weights.some(value => !Number.isInteger(value) || value < 0 || value > 1000000) || !form.roulette.weights.some(value => value > 0) || form.roulette.multipliers.length !== 5 || form.roulette.multipliers.some(value => !Number.isFinite(value) || value < 0 || value > 1000 || Math.abs(value * 100 - Math.round(value * 100)) > 1e-7))) { error.value = 'Проверьте время, ставки, веса и коэффициенты рулетки.'; return false }
  if (form.caseSettings && (!['AUTO', 'HOST'].includes(form.caseSettings.launchMode) || !form.caseSettings.sectors.length || form.caseSettings.sectors.length > 50 || form.caseSettings.sectors.some(sector => typeof sector.title !== 'string' || !sector.title.trim() || sector.title.length > 200 || !Number.isInteger(sector.weight) || sector.weight < 0 || sector.weight > 1000000 || (sector.kind === 'POINTS' ? !Number.isInteger(sector.amount) || sector.amount! < -1000000000 || sector.amount! > 1000000000 : sector.kind === 'PERCENT' ? !Number.isInteger(sector.minPercent) || !Number.isInteger(sector.maxPercent) || sector.minPercent! < -100 || sector.maxPercent! > 1000 || sector.minPercent! > sector.maxPercent! : true)) || !form.caseSettings.sectors.some(sector => sector.weight > 0))) { error.value = 'Проверьте режим запуска, названия, веса и эффекты секторов кейса.'; return false }
  if (form.auction && (!Number.isInteger(form.auction.seconds) || form.auction.seconds < 1 || form.auction.seconds > 3600 || !Number.isInteger(form.auction.minimumStep) || form.auction.minimumStep < 1 || form.auction.minimumStep > 1000000 || !Number.isInteger(form.auction.extensionSeconds) || form.auction.extensionSeconds < 0 || form.auction.extensionSeconds > 3600 || form.auction.lots.some(lot => !Number.isInteger(lot.startPrice) || lot.startPrice < 0 || lot.startPrice > 1000000000))) { error.value = 'Проверьте время торгов, шаг, продление и начальные цены лотов.'; return false }
  if (form.jeopardy && (!Number.isInteger(form.jeopardy.seconds) || form.jeopardy.seconds < 1 || form.jeopardy.seconds > 3600 || (form.jeopardy.wrongPenalty !== null && (!Number.isInteger(form.jeopardy.wrongPenalty) || form.jeopardy.wrongPenalty < 0 || form.jeopardy.wrongPenalty > 1000000)) || !Number.isInteger(form.jeopardy.manualBonusPercent ?? 100) || (form.jeopardy.manualBonusPercent ?? 100) < 100 || (form.jeopardy.manualBonusPercent ?? 100) > 1000)) { error.value = 'Проверьте время, штраф и коэффициент ответа.'; return false }
  if (numeric.some(value => !Number.isInteger(value) || value < 0 || value > 1000000) || (form.quiz && (form.quiz.seconds < 1 || form.quiz.seconds > 3600)) || (form.market && (form.market.seconds < 1 || form.market.seconds > 3600 || form.market.minBet > form.market.maxBet))) { error.value = 'Проверьте время и диапазон ставок или баллов.'; return false }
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
  const next = [...game.value.stages]
  const from = next.findIndex(stage => stage.id === id)
  const to = next.findIndex(stage => stage.id === targetId)
  if (from < 0 || to < 0) return
  const [moved] = next.splice(from, 1)
  if (moved) {
    next.splice(to, 0, moved)
    void save({ ...game.value, stages: next })
  }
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

// Метаданные типов этапов для карточек конструктора.
const stageTypeMeta: Record<string, { label: string; tone: 'teal' | 'orange' | 'terracotta' | 'navy' | 'sage' | 'neutral'; hint: string }> = {
  QUIZ: { label: 'Викторина', tone: 'teal', hint: 'Вопросы с вариантами ответа' },
  JEOPARDY: { label: 'Своя игра', tone: 'terracotta', hint: 'Категории, стоимости и «Готов»' },
  MARKET: { label: 'Рынок прогнозов', tone: 'orange', hint: 'Ставки на два исхода' },
  AUCTION: { label: 'Аукцион', tone: 'navy', hint: 'Лоты и повышение ставок' },
  ROULETTE: { label: 'Рулетка', tone: 'sage', hint: 'Ставки и колесо 0–36' },
  CASE: { label: 'Кейс', tone: 'terracotta', hint: 'Случайные секторы и эффекты' },
}
function stageMeta(type: string) {
  return stageTypeMeta[type] ?? { label: `Неизвестный тип: ${type}`, tone: 'neutral' as const, hint: 'Этот тип этапа пока не поддерживается' }
}
function stageDisplayTitle(stage: GameStage) {
  if (stage.type === 'MARKET') return stage.market?.question?.trim() || stage.title || 'Рынок прогнозов'
  return collectionsById.value.get(stage.deckId ?? '')?.title ?? stage.title
}
function stageSubtitle(stage: GameStage) {
  if (stage.type === 'QUIZ' || stage.type === 'JEOPARDY') {
    if (!stage.deckId) return 'Коллекция не выбрана'
    if (stage.deckId && collectionsById.value.has(stage.deckId)) return 'Коллекция: ' + collectionsById.value.get(stage.deckId)!.title
    return 'Коллекция: ' + stage.title
  }
  return stageMeta(stage.type).hint
}
function stageDeckWarning(stage: GameStage) {
  if ((stage.type !== 'QUIZ' && stage.type !== 'JEOPARDY') || !stage.deckId) return ''
  if (collectionsById.value.has(stage.deckId)) return ''
  const status = deckStatuses.value[stage.deckId]
  if (status === 'unavailable') return 'Коллекция недоступна. Выберите другую или уберите этап.'
  if (status === 'unknown') return 'Не удалось проверить доступ к коллекции.'
  return 'Коллекции нет в списке ваших коллекций или доступ не проверен.'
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
      <NuxtLink to="/games" class="btn-ghost -ml-2">
        <AppIcon name="arrow-left" :size="16" /> Мои игры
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
        <div class="retro-panel">
          <div class="flex flex-wrap items-start justify-between gap-4">
            <div class="min-w-0 flex-1">
              <p class="eyebrow">Конструктор игры</p>
              <h1 id="game-title" class="mt-1 min-w-0">
                <UInput
                  v-if="renaming"
                  v-model="title"
                  autofocus
                  maxlength="200"
                  aria-label="Название игры"
                  class="settings-input !text-xl font-bold sm:!text-2xl"
                  @update:model-value="scheduleRename"
                  @blur="renameGame"
                  @keydown.enter.prevent="renameGame"
                  @keydown.esc="cancelRename"
                />
                <button
                  v-else-if="!localMode"
                  type="button"
                  class="heading-display group inline-flex max-w-full items-start gap-2 break-words rounded-control text-left text-2xl leading-tight transition-colors hover:text-brand-primary sm:text-3xl"
                  aria-label="Изменить название игры"
                  @click="toggleRename"
                >
                  <span class="min-w-0 break-words">{{ game.title }}</span>
                  <AppIcon name="pen" :size="16" class="mt-2 shrink-0 text-muted transition-colors group-hover:text-brand-primary" />
                </button>
                <span v-else class="heading-display break-words text-2xl leading-tight sm:text-3xl">{{ game.title }}</span>
              </h1>
              <div class="mt-3 flex flex-wrap items-center gap-2">
                <StatusBadge :tone="saveStatus.tone === 'success' ? 'sage' : saveStatus.tone === 'error' ? 'danger' : saveStatus.tone === 'warning' ? 'orange' : 'teal'">
                  <span aria-hidden="true">{{ saveStatus.tone === 'success' ? '✓' : saveStatus.tone === 'warning' ? '!' : saveStatus.tone === 'error' ? '✕' : '…' }}</span>
                  {{ saveStatus.text }}
                </StatusBadge>
                <StatusBadge v-if="!localMode" tone="navy">{{ stages.length }} {{ stages.length === 1 ? 'этап' : (stages.length >= 2 && stages.length <= 4) ? 'этапа' : 'этапов' }}</StatusBadge>
              </div>
            </div>
            <div v-if="!localMode" class="flex flex-wrap items-center gap-2">
              <button type="button" class="btn-secondary" :disabled="pending" :aria-expanded="gameSettingsOpen" @click="showGameSettings">
                <AppIcon name="settings" :size="16" /> Общие настройки
              </button>
              <button type="button" class="btn-primary" :disabled="pending" @click="openLobby">
                <AppIcon name="play" :size="16" /> Играть
              </button>
            </div>
          </div>
          <p class="mt-4 text-sm leading-6 text-muted">Соберите сценарий из этапов сверху вниз. Настройки сохраняются автоматически. Когда всё готово, нажмите «Играть» — откроется лобби с кодом для игроков.</p>

          <div v-if="localMode" class="mt-4 rounded-control border-2 border-orange-300 bg-orange-50 p-4">
            <p class="text-sm font-semibold text-orange-800">Локальный черновик доступен только в этом браузере.</p>
            <p class="mt-1 text-sm leading-5 text-orange-800">После переноса на сервер запись удалится из браузера. Недоступные коллекции сохранятся как ссылки — их можно заменить после переноса.</p>
            <button type="button" class="btn-primary mt-3" :disabled="pending || loadingCollections" @click="transfer">
              Перенести на сервер
            </button>
          </div>
        </div>

        <!-- Общие настройки -->
        <form v-if="gameSettingsOpen" class="retro-panel mt-4 space-y-5" @submit.prevent="saveGameSettings()">
          <div class="flex items-start justify-between gap-3">
            <div>
              <p class="eyebrow">Весь сценарий</p>
              <h2 class="heading-display mt-1 text-xl">Общие настройки</h2>
            </div>
            <button type="button" class="icon-btn" aria-label="Закрыть общие настройки" @click="closeGameSettings">
              <AppIcon name="xmark" :size="16" />
            </button>
          </div>

          <fieldset class="rounded-control border-2 border-divider bg-surface p-4">
            <legend class="px-1.5 text-sm font-bold text-content">Стартовый баланс</legend>
            <label class="block text-sm font-semibold">Начальный баланс игрока
              <UInput v-model.number="initialBalance" class="settings-input" type="number" min="0" max="1000000" :disabled="pending" required />
            </label>
            <p class="mt-1.5 text-sm text-muted">Сколько баллов получает каждый игрок при старте игры. Можно оставить 0.</p>
          </fieldset>

          <fieldset class="rounded-control border-2 border-divider bg-surface p-4">
            <legend class="px-1.5 text-sm font-bold text-content">Переход между вопросами</legend>
            <label class="flex min-h-11 items-center gap-2 text-sm font-semibold">
              <UCheckbox v-model="transitionEnabled" :disabled="pending" /> Автоматически переходить после результата
            </label>
            <label class="mt-3 block max-w-xs text-sm font-semibold">Время показа результата, сек.
              <UInput v-model.number="transitionDelay" class="settings-input" type="number" min="3" max="120" :disabled="pending" required />
            </label>
            <p class="mt-1.5 text-sm text-muted">Задержку можно менять в лобби и во время игры.</p>
          </fieldset>

          <fieldset class="space-y-3 rounded-control border-2 border-divider bg-surface p-4" :disabled="pending">
            <legend class="px-1.5 text-sm font-bold text-content">Динамический баланс</legend>
            <label class="flex min-h-11 items-center gap-2 text-sm font-semibold">
              <UCheckbox v-model="dynamicBalance.enabled" /> Включить модификаторы награды по месту
            </label>
            <template v-if="dynamicBalance.enabled">
              <p class="text-sm text-muted">Проценты применяются только к положительной награде. Места определяются до начала раунда.</p>
              <div class="grid gap-3 sm:grid-cols-2">
                <div class="space-y-2">
                  <p class="text-xs font-bold uppercase tracking-wider text-terracotta-700">Штрафы лидерам</p>
                  <label v-for="(_, index) in dynamicBalance.leaderPenalties" :key="`leader-${index}`" class="block text-sm font-semibold">{{ index + 1 }} место, %<UInput v-model.number="dynamicBalance.leaderPenalties[index]" type="number" min="0" max="100" required class="settings-input" /></label>
                </div>
                <div class="space-y-2">
                  <p class="text-xs font-bold uppercase tracking-wider text-sage-700">Бонусы отстающим</p>
                  <label v-for="(_, index) in dynamicBalance.trailingBonuses" :key="`trailing-${index}`" class="block text-sm font-semibold">{{ index + 1 }} с конца, %<UInput v-model.number="dynamicBalance.trailingBonuses[index]" type="number" min="0" max="100" required class="settings-input" /></label>
                </div>
              </div>
            </template>
            <label class="flex min-h-11 items-center gap-2 text-sm font-semibold">
              <UCheckbox v-model="dynamicBalance.reductionEnabled" /> Бросать кубик лидеру при большом отрыве
            </label>
            <template v-if="dynamicBalance.reductionEnabled">
              <div class="grid gap-3 sm:grid-cols-2">
                <label class="block text-sm font-semibold">Порог отрыва от второго места, %<UInput :model-value="dynamicBalance.leadThresholdPercent ?? 0" type="number" min="0" max="1000000000" required class="settings-input" @update:model-value="dynamicBalance.leadThresholdPercent = $event === '' ? null : Number($event)" /></label>
                <label class="block text-sm font-semibold">Граней из шести для уменьшения баланса вдвое<UInput v-model.number="dynamicBalance.reductionFaces" type="number" min="1" max="6" required class="settings-input" /></label>
              </div>
              <p class="text-sm text-muted">Отрыв считается от положительного баланса второго игрока. При ничьей или неположительном балансе второго места бросок не делается.</p>
            </template>
          </fieldset>

          <div class="flex flex-wrap items-center gap-3">
            <button v-if="gameSettingsDirty" type="button" class="btn-ghost" :disabled="pending" @click="resetGameSettings">Отменить изменения</button>
            <p class="text-sm font-semibold text-muted" role="status">{{ gameSettingsDirty ? 'Ожидаем сохранения изменений…' : 'Настройки сохранены.' }}</p>
          </div>
        </form>

        <details v-if="localMode" class="retro-panel mt-4">
          <summary class="min-h-11 cursor-pointer py-2 text-sm font-semibold">Показать исходные данные черновика</summary>
          <pre class="mt-2 whitespace-pre-wrap break-all rounded-control bg-raised p-3 text-xs">{{ JSON.stringify(localGame, null, 2) }}</pre>
        </details>

        <!-- Этапы -->
        <div class="mt-8 flex flex-wrap items-end justify-between gap-3">
          <div>
            <p class="eyebrow">Сценарий</p>
            <h2 class="heading-display mt-1 text-2xl">Этапы игры</h2>
          </div>
          <p class="text-sm text-muted">Перетаскивайте карточки или используйте стрелки, чтобы изменить порядок.</p>
        </div>

        <fieldset :disabled="pending || localMode" class="mt-4 min-w-0">
          <ol class="space-y-3">
            <li class="flex items-center gap-3 rounded-control border-2 border-dashed border-divider bg-surface px-4 py-3 text-sm font-semibold text-muted">
              <span class="grid h-9 w-9 shrink-0 place-items-center rounded-lg bg-raised text-navy-600" aria-hidden="true"><AppIcon name="user" :size="16" /></span>
              <span>Лобби</span>
              <span class="text-xs font-normal">— игроки входят по коду или ссылке</span>
            </li>

            <li
              v-for="(stage, index) in stages"
              :key="stage.id"
              class="retro-card overflow-hidden transition-all"
              :class="{ 'ring-2 ring-teal-500 ring-offset-2 ring-offset-canvas': dropTarget === stage.id, 'opacity-50': dragging === stage.id }"
              @dragover="dragOver(stage.id, $event)"
              @drop="drop(stage.id, $event)"
            >
              <div class="flex flex-wrap items-start gap-3 p-4 sm:flex-nowrap sm:items-center">
                <span
                  class="hidden h-11 w-10 shrink-0 cursor-grab place-items-center rounded-control text-muted transition-colors hover:bg-raised hover:text-content active:cursor-grabbing sm:grid"
                  draggable="true"
                  title="Перетащить этап"
                  aria-hidden="true"
                  @dragstart="startDrag(stage.id, $event)"
                  @dragend="endDrag"
                >
                  <AppIcon name="grip" :size="16" />
                </span>
                <span class="grid h-9 w-9 shrink-0 place-items-center rounded-lg bg-navy-600 font-display text-sm text-peach-100" aria-hidden="true">{{ index + 1 }}</span>
                <div class="min-w-0 flex-1">
                  <StatusBadge :tone="stageMeta(stage.type).tone">{{ stageMeta(stage.type).label }}</StatusBadge>
                  <p class="mt-1.5 break-words font-bold leading-6 text-content">{{ stageDisplayTitle(stage) }}</p>
                  <p class="text-sm text-muted">{{ stageSubtitle(stage) }}</p>
                  <p v-if="stageDeckWarning(stage)" class="mt-1 text-sm font-semibold text-danger" role="alert"><span aria-hidden="true">! </span>{{ stageDeckWarning(stage) }}</p>
                </div>
                <div class="flex w-full flex-wrap items-center gap-1 sm:w-auto sm:shrink-0">
                  <button type="button" class="icon-btn" :disabled="index === 0 || stageDirty || pending" :aria-label="`Переместить выше: ${stage.title}`" title="Выше" @click="moveStage(stage.id, stages[index - 1]?.id)">
                    <AppIcon name="chevron-up" :size="15" />
                  </button>
                  <button type="button" class="icon-btn" :disabled="index === stages.length - 1 || stageDirty || pending" :aria-label="`Переместить ниже: ${stage.title}`" title="Ниже" @click="moveStage(stage.id, stages[index + 1]?.id)">
                    <AppIcon name="chevron-down" :size="15" />
                  </button>
                  <button
                    type="button"
                    class="btn-secondary !px-3"
                    :aria-label="`Настройки этапа «${stage.title}»`"
                    :aria-expanded="editingStage === stage.id"
                    @click="editStage(stage)"
                  >
                    <AppIcon name="settings" :size="15" /> <span class="hidden sm:inline">Настроить</span>
                  </button>
                  <button type="button" class="icon-btn hover:!border-danger/40 hover:!text-danger" :disabled="pending" :aria-label="`Удалить этап «${stage.title}»`" title="Удалить этап" @click="requestRemoveStage(stage)">
                    <AppIcon name="trash" :size="16" />
                  </button>
                </div>
              </div>

              <div v-if="stageToRemove?.id === stage.id" class="border-t-2 border-divider bg-red-50 p-4">
                <ConfirmInline
                  :title="`Удалить этап «${stage.title}»?`"
                  text="Этап исчезнет из сценария. Коллекция карточек или лоты останутся на месте, но вернуть этап можно только добавив его заново."
                  confirm-label="Удалить этап"
                  :busy="pending"
                  @confirm="removeStage(stageToRemove.id)"
                  @cancel="cancelRemoveStage"
                />
              </div>

              <div v-if="editingStage === stage.id && stageForm" class="space-y-5 border-t-2 border-divider bg-surface p-4 sm:p-5">
                <div class="flex flex-wrap items-center justify-between gap-2">
                  <h3 class="heading-display text-lg">Настройки этапа «{{ stageDisplayTitle(stage) }}»</h3>
                  <div class="flex flex-wrap items-center gap-2">
                    <NuxtLink v-if="stage.type === 'QUIZ' && collectionsById.has(stage.deckId ?? '')" :to="`/decks/${stage.deckId}`" class="link text-sm">Открыть карточки</NuxtLink>
                    <NuxtLink v-if="stageForm.jeopardy && stageForm.deckId" :to="`/decks/${stageForm.deckId}`" class="link text-sm">Редактировать категории и карточки</NuxtLink>
                  </div>
                </div>

                <p v-if="stageDeckWarning(stage)" class="rounded-control border-2 border-danger/40 bg-red-50 px-3 py-2 text-sm font-semibold text-danger" role="alert">{{ stageDeckWarning(stage) }}</p>

                <label v-if="!localMode && stage.type === 'QUIZ'" class="block text-sm font-semibold">
                  Прикрепить или заменить коллекцию
                  <USelectMenu
                    class="mt-1.5"
                    :model-value="stage.deckId ?? ''"
                    :options="collections.filter(item => item.type === 'QUIZ').map(item => ({ label: item.title, value: item.id }))"
                    value-attribute="value"
                    searchable
                    searchable-placeholder="Поиск коллекции"
                    placeholder="Выберите коллекцию"
                    :disabled="stageDirty || loadingCollections || !!collectionsError"
                    @update:model-value="changeCollection(stage.id, $event)"
                  >
                    <template #empty>Подходящих коллекций нет.</template>
                    <template #option-empty="{ query }">Ничего не найдено по «{{ query }}»</template>
                  </USelectMenu>
                </label>

                <form class="space-y-5" @submit.prevent="saveStageSettings()">
                  <!-- Викторина -->
                  <fieldset v-if="stageForm.quiz" class="rounded-control border-2 border-divider bg-canvas p-4">
                    <legend class="px-1.5 text-sm font-bold text-teal-700">Правила викторины</legend>
                    <div class="grid gap-4 sm:grid-cols-2">
                      <label class="block text-sm font-semibold">Время ответа, сек.<UInput v-model.number="stageForm.quiz.seconds" class="settings-input" type="number" min="1" max="3600" required /></label>
                      <label class="block text-sm font-semibold">Баллы за верный ответ<UInput v-model.number="stageForm.quiz.points" class="settings-input" type="number" min="0" max="1000000" required /></label>
                      <label class="block text-sm font-semibold">Максимальный бонус за скорость<UInput v-model.number="stageForm.quiz.speedBonus" class="settings-input" type="number" min="0" max="1000000" required /></label>
                      <label class="block text-sm font-semibold">Штраф за неверный ответ<UInput v-model.number="stageForm.quiz.wrongPenalty" class="settings-input" type="number" min="0" max="1000000" required /></label>
                    </div>
                    <p class="mt-3 text-sm text-muted">Бонус за скорость линейно уменьшается от максимума до нуля за отведённое время. Время и начисления считает сервер.</p>
                  </fieldset>

                  <!-- Своя игра -->
                  <fieldset v-if="stageForm.jeopardy" class="space-y-4 rounded-control border-2 border-divider bg-canvas p-4">
                    <legend class="px-1.5 text-sm font-bold text-terracotta-700">Правила «Своей игры»</legend>
                    <p class="text-sm leading-6 text-muted">Категории и стоимость вопросов задаются в коллекции. Право ответа получает первый нажавший «Готов».</p>
                    <fieldset class="space-y-2 rounded-control border-2 border-divider bg-surface p-3">
                      <legend class="px-1 text-sm font-bold">Выбор вопроса</legend>
                      <label class="flex min-h-11 items-center gap-2 text-sm"><input v-model="stageForm.jeopardy.selectionMode" type="radio" value="HOST" name="jeopardy-selection"> Выбирает ведущий</label>
                      <label class="flex min-h-11 items-center gap-2 text-sm"><input v-model="stageForm.jeopardy.selectionMode" type="radio" value="VOTE" name="jeopardy-selection"> Общее голосование</label>
                      <label class="flex min-h-11 items-center gap-2 text-sm"><input v-model="stageForm.jeopardy.selectionMode" type="radio" value="ROUND_ROBIN" name="jeopardy-selection"> Игроки по очереди</label>
                      <fieldset v-if="stageForm.jeopardy.selectionMode === 'VOTE'" class="ml-4 border-l-2 border-divider pl-4">
                        <legend class="text-sm font-bold">Завершение голосования</legend>
                        <label class="flex min-h-11 items-center gap-2 text-sm"><input v-model="stageForm.jeopardy.voteCloseMode" type="radio" value="ALL" name="jeopardy-vote-close"> Когда проголосуют все игроки</label>
                        <label class="flex min-h-11 items-center gap-2 text-sm"><input v-model="stageForm.jeopardy.voteCloseMode" type="radio" value="HOST" name="jeopardy-vote-close"> По решению ведущего</label>
                        <p class="text-sm text-muted">При равенстве голосов сервер случайно выберет один из лидирующих вопросов.</p>
                      </fieldset>
                    </fieldset>
                    <div class="grid gap-4 sm:grid-cols-2">
                      <label class="block text-sm font-semibold">Время приёма готовности, сек.<UInput v-model.number="stageForm.jeopardy.seconds" type="number" min="1" max="3600" required class="settings-input" /></label>
                      <label class="block text-sm font-semibold">Начисление за устный ответ, % от стоимости<UInput v-model.number="stageForm.jeopardy.manualBonusPercent" type="number" min="100" max="1000" required class="settings-input" /></label>
                      <div class="sm:col-span-2">
                        <label class="flex min-h-11 items-center gap-2 text-sm font-semibold"><UCheckbox :model-value="stageForm.jeopardy.wrongPenalty === null" @update:model-value="stageForm.jeopardy.wrongPenalty = $event ? null : 0" /> Штраф равен стоимости вопроса</label>
                        <label v-if="stageForm.jeopardy.wrongPenalty !== null" class="mt-2 block max-w-xs text-sm font-semibold">Фиксированный штраф за неверный ответ<UInput v-model.number="stageForm.jeopardy.wrongPenalty" type="number" min="0" max="1000000" required class="settings-input" /></label>
                        <p class="mt-1 text-sm text-muted">Ноль отключает штраф. Карточки с вариантами проверяются автоматически, карточки без вариантов оценивает ведущий.</p>
                      </div>
                    </div>

                    <template v-if="!stageForm.deckId">
                      <div class="rounded-control border-2 border-orange-300 bg-orange-50 p-3 text-sm text-orange-800">
                        Это прежний формат поля. Добавьте коллекцию «Своя игра», чтобы управлять категориями в редакторе карточек.
                      </div>
                      <p v-if="collectionsError" class="text-sm font-semibold text-danger" role="alert">{{ collectionsError }} <button type="button" class="underline" @click="loadCollections">Повторить</button></p>
                      <div v-for="(category, categoryIndex) in stageForm.jeopardy.categories" :key="category.id" class="space-y-3 rounded-control border border-divider bg-surface p-4">
                        <label class="block text-sm font-semibold">Название категории<UInput v-model="category.title" maxlength="200" required class="settings-input" /></label>
                        <p class="text-sm text-muted">Коллекция: {{ collectionsById.get(category.deckId)?.title ?? category.deckId }}</p>
                        <div v-for="price in category.prices" :key="price.cardId" class="space-y-2 rounded-control border border-divider bg-canvas p-3">
                          <BlocksView v-if="categoryQuestion(category.deckId, price.cardId)" :blocks="categoryQuestion(category.deckId, price.cardId)!" />
                          <p v-else class="text-sm text-muted">{{ categoryCardErrors[category.deckId] ? 'Коллекция недоступна.' : categoryCards[category.deckId] ? 'Вопрос недоступен для предпросмотра.' : 'Загружаем вопрос…' }} Идентификатор: {{ price.cardId }}</p>
                          <label class="block max-w-xs text-sm font-semibold">Стоимость вопроса<UInput v-model.number="price.points" type="number" min="1" max="1000000" required class="settings-input" /></label>
                        </div>
                        <div class="flex flex-wrap gap-2">
                          <button type="button" class="btn-ghost !min-h-9 !px-2.5 !py-1.5 !text-xs" :disabled="categoryIndex === 0" @click="moveCategory(categoryIndex, -1)">Выше</button>
                          <button type="button" class="btn-ghost !min-h-9 !px-2.5 !py-1.5 !text-xs" :disabled="categoryIndex === stageForm.jeopardy.categories.length - 1" @click="moveCategory(categoryIndex, 1)">Ниже</button>
                          <button type="button" class="btn-ghost !min-h-9 !px-2.5 !py-1.5 !text-xs !text-danger" @click="stageForm.jeopardy.categories.splice(categoryIndex, 1)">Убрать категорию</button>
                        </div>
                      </div>
                      <div class="flex flex-wrap items-center gap-2">
                        <span class="text-sm font-semibold">Коллекция для новой категории:</span>
                        <UButton type="button" variant="outline" :disabled="loadingCollections || categoryLoading" @click="openCategoryPicker">{{ collectionsById.get(categoryDeck)?.title ?? 'Найти коллекцию' }}</UButton>
                        <button type="button" class="btn-secondary" :disabled="!categoryDeck || categoryLoading || !!collectionsError" @click="addCategory">{{ categoryLoading ? 'Загружаем карточки…' : 'Добавить категорию' }}</button>
                      </div>
                      <UModal v-model="categoryPickerOpen">
                        <div class="bg-surface p-5 text-content">
                          <h2 class="heading-display text-xl">Выберите коллекцию</h2>
                          <UInput v-model="categorySearch" autofocus class="mt-4" aria-label="Поиск коллекции" placeholder="Поиск по названию" />
                          <p v-if="!matchedCategoryDecks.length" class="mt-4 text-muted">Коллекции не найдены.</p>
                          <ul v-else class="mt-3 max-h-80 space-y-1 overflow-y-auto">
                            <li v-for="deck in matchedCategoryDecks" :key="deck.id">
                              <button type="button" class="btn-ghost w-full !justify-start" @click="chooseCategoryDeck(deck.id)">{{ deck.title }}</button>
                            </li>
                          </ul>
                          <p v-if="matchedCategoryDecks.length === 50" class="mt-3 text-sm text-muted">Показаны первые 50 результатов. Уточните поиск.</p>
                        </div>
                      </UModal>
                    </template>
                  </fieldset>

                  <!-- Рынок -->
                  <fieldset v-if="stageForm.market" class="space-y-4 rounded-control border-2 border-divider bg-canvas p-4">
                    <legend class="px-1.5 text-sm font-bold text-orange-700">Рынок прогнозов</legend>
                    <div class="grid gap-4 sm:grid-cols-2">
                      <label class="block text-sm font-semibold sm:col-span-2">Событие<UTextarea v-model="stageForm.market.question" class="settings-input" :maxlength="500" :rows="2" placeholder="Утонет ли Губка Боб?" /></label>
                      <MediaUpload class="sm:col-span-2" :path="`/api/events/${route.params.id}/images`" :image-id="stageForm.market.imageId" @update:image-id="stageForm.market.imageId = $event" />
                      <label class="block text-sm font-semibold">Первый исход<UInput v-model="stageForm.market.outcomeA" class="settings-input" maxlength="200" /></label>
                      <label class="block text-sm font-semibold">Второй исход<UInput v-model="stageForm.market.outcomeB" class="settings-input" maxlength="200" /></label>
                      <fieldset class="space-y-1 rounded-control border-2 border-divider bg-surface p-3 sm:col-span-2">
                        <legend class="px-1 text-sm font-bold">Как определяется исход</legend>
                        <label class="flex min-h-11 items-center gap-2 text-sm"><input v-model="stageForm.market.presetOutcome" type="radio" :value="null" name="market-outcome" @change="stageForm.market.videoId = null"> Выбирает ведущий после закрытия ставок</label>
                        <label class="flex min-h-11 items-center gap-2 text-sm"><input v-model="stageForm.market.presetOutcome" type="radio" :value="0" name="market-outcome"> Задан заранее: {{ stageForm.market.outcomeA || 'первый исход' }}</label>
                        <label class="flex min-h-11 items-center gap-2 text-sm"><input v-model="stageForm.market.presetOutcome" type="radio" :value="1" name="market-outcome"> Задан заранее: {{ stageForm.market.outcomeB || 'второй исход' }}</label>
                        <p class="text-sm text-muted">Игроки не увидят заданный исход до раскрытия результата.</p>
                      </fieldset>
                      <div class="sm:col-span-2">
                        <MarketVideoUpload v-if="stageForm.market.presetOutcome != null" :event-id="String(route.params.id)" :video-id="stageForm.market.videoId" @update:video-id="stageForm.market.videoId = $event" />
                        <div v-else class="rounded-control border-2 border-dashed border-divider bg-surface p-3">
                          <p class="text-sm font-bold">Видео раскрытия</p>
                          <p class="mt-1 text-sm text-muted">Чтобы загрузить видео, выберите выше заранее заданный исход. После видео он раскроется автоматически.</p>
                        </div>
                      </div>
                      <label class="block text-sm font-semibold">Время ставок, сек.<UInput v-model.number="stageForm.market.seconds" class="settings-input" type="number" min="1" max="3600" required /></label>
                      <label class="block text-sm font-semibold">Минимальная ставка<UInput v-model.number="stageForm.market.minBet" class="settings-input" type="number" min="0" max="1000000" required /></label>
                      <p class="self-end text-sm leading-5 text-muted">Максимальная ставка не ограничена: игрок может поставить до своего доступного баланса.</p>
                      <div class="flex flex-col gap-1 sm:col-span-2">
                        <label class="flex min-h-11 items-center gap-2 text-sm font-semibold"><UCheckbox v-model="stageForm.market.allowChange" /> Разрешить изменение ставки до закрытия</label>
                        <label class="flex min-h-11 items-center gap-2 text-sm font-semibold"><UCheckbox v-model="stageForm.market.showPool" /> Показывать банк ставок</label>
                      </div>
                      <label class="block text-sm font-semibold">Если никто не угадал<USelect v-model="stageForm.market.noWinners" class="mt-1.5" :options="[{ label: 'Ничего не начислять', value: 'NONE' }, { label: 'Вернуть ставки', value: 'RETURN' }, { label: 'Начислить всем', value: 'REWARD' }, { label: 'Оштрафовать всех', value: 'PENALTY' }]" /></label>
                      <label v-if="['REWARD', 'PENALTY'].includes(stageForm.market.noWinners)" class="block text-sm font-semibold">Сумма на игрока<UInput v-model.number="stageForm.market.noWinnersAmount" class="settings-input" type="number" min="0" max="1000000" required /></label>
                      <label class="block text-sm font-semibold">Если ставок нет<USelect v-model="stageForm.market.noBets" class="mt-1.5" :options="[{ label: 'Ничего не делать', value: 'NONE' }, { label: 'Начислить всем', value: 'REWARD' }, { label: 'Оштрафовать всех', value: 'PENALTY' }]" /></label>
                      <label v-if="stageForm.market.noBets !== 'NONE'" class="block text-sm font-semibold">Сумма на игрока<UInput v-model.number="stageForm.market.noBetsAmount" class="settings-input" type="number" min="0" max="1000000" required /></label>
                    </div>
                  </fieldset>

                  <!-- Рулетка -->
                  <fieldset v-if="stageForm.roulette" class="space-y-4 rounded-control border-2 border-divider bg-canvas p-4">
                    <legend class="px-1.5 text-sm font-bold text-sage-700">Рулетка</legend>
                    <div class="grid gap-4 sm:grid-cols-3">
                      <label class="block text-sm font-semibold">Время ставок, сек.<UInput v-model.number="stageForm.roulette.seconds" class="settings-input" type="number" min="1" max="3600" required /></label>
                      <label class="block text-sm font-semibold">Минимальная ставка<UInput v-model.number="stageForm.roulette.minBet" class="settings-input" type="number" min="1" max="1000000" required /></label>
                    </div>
                    <p class="-mt-2 text-sm leading-5 text-muted">Максимальная ставка не ограничена: игрок может поставить до своего свободного баланса.</p>
                    <fieldset>
                      <legend class="text-sm font-bold text-content">Коэффициенты выплат <span class="font-normal text-muted">(с возвратом ставки)</span></legend>
                      <div class="mt-2 grid gap-3 sm:grid-cols-5">
                        <label v-for="(label, multiplierIndex) in ['Число', 'Красное', 'Чёрное', 'Чётное', 'Нечётное']" :key="label" class="block text-sm font-semibold">{{ label }}<UInput v-model.number="stageForm.roulette.multipliers[multiplierIndex]" class="settings-input" type="number" min="0" max="1000" step="0.01" required /></label>
                      </div>
                    </fieldset>
                    <details class="rounded-control border-2 border-divider bg-surface p-3">
                      <summary class="min-h-11 cursor-pointer py-2 text-sm font-bold">Веса секторов</summary>
                      <p class="text-sm text-muted">Ноль исключает сектор. При равных весах все числа равновероятны.</p>
                      <div class="mt-3 grid grid-cols-3 gap-2 sm:grid-cols-6 lg:grid-cols-8">
                        <label v-for="(_, number) in stageForm.roulette.weights" :key="number" class="block text-xs font-semibold text-muted">{{ number }}<UInput v-model.number="stageForm.roulette.weights[number]" type="number" min="0" max="1000000" required class="settings-input !mt-0.5" /></label>
                      </div>
                    </details>
                  </fieldset>

                  <!-- Кейс -->
                  <fieldset v-if="stageForm.caseSettings" class="space-y-4 rounded-control border-2 border-divider bg-canvas p-4">
                    <legend class="px-1.5 text-sm font-bold text-terracotta-700">Кейс</legend>
                    <label class="block max-w-xs text-sm font-semibold">Запуск этапа
                      <USelect
                        class="mt-1.5"
                        :model-value="stageForm.caseSettings.launchMode"
                        :options="[{ label: 'Автоматически после отсчёта', value: 'AUTO' }, { label: 'По кнопке ведущего', value: 'HOST' }]"
                        @update:model-value="stageForm.caseSettings.launchMode = $event === 'HOST' ? 'HOST' : 'AUTO'"
                      />
                    </label>
                    <p class="text-sm leading-6 text-muted">У каждого активного игрока свой серверный бросок по весам секторов. Эффект применяется к балансу каждого игрока отдельно; на положительный результат действуют модификаторы динамического баланса. Баланс может стать отрицательным.</p>

                    <div v-for="(sector, sectorIndex) in stageForm.caseSettings.sectors" :key="sector.id" class="space-y-3 rounded-control border-2 border-divider bg-surface p-4">
                      <div class="flex items-center justify-between gap-2">
                        <span class="text-xs font-bold uppercase tracking-wider text-muted">Сектор {{ sectorIndex + 1 }}</span>
                        <div class="flex flex-wrap gap-1">
                          <button type="button" class="icon-btn !h-9 !w-9" :disabled="sectorIndex === 0" aria-label="Переместить сектор выше" @click="moveCaseSector(sectorIndex, -1)"><AppIcon name="chevron-up" :size="14" /></button>
                          <button type="button" class="icon-btn !h-9 !w-9" :disabled="sectorIndex === stageForm.caseSettings.sectors.length - 1" aria-label="Переместить сектор ниже" @click="moveCaseSector(sectorIndex, 1)"><AppIcon name="chevron-down" :size="14" /></button>
                          <button type="button" class="icon-btn !h-9 !w-9 hover:!border-danger/40 hover:!text-danger" aria-label="Удалить сектор" @click="stageForm.caseSettings.sectors.splice(sectorIndex, 1)"><AppIcon name="trash" :size="15" /></button>
                        </div>
                      </div>
                      <label class="block text-sm font-semibold">Название сектора<UInput v-model="sector.title" maxlength="200" placeholder="Например, «Крупный выигрыш»" required class="settings-input" /></label>
                      <div class="grid gap-3 sm:grid-cols-3">
                        <label class="block text-sm font-semibold">Вес<UInput v-model.number="sector.weight" type="number" min="0" max="1000000" required class="settings-input" /></label>
                        <label class="block text-sm font-semibold">Эффект
                          <USelect class="mt-1.5" :model-value="sector.kind" :options="[{ label: 'Баллы (±)', value: 'POINTS' }, { label: 'Процент от баланса', value: 'PERCENT' }]" @update:model-value="changeCaseKind(sector, String($event))" />
                        </label>
                        <label v-if="sector.kind === 'POINTS'" class="block text-sm font-semibold">Баллы (можно минус)<UInput :model-value="sector.amount ?? 0" type="number" min="-1000000000" max="1000000000" required class="settings-input" @update:model-value="setCaseNumber(sector, 'amount', $event)" /></label>
                      </div>
                      <div v-if="sector.kind === 'PERCENT'" class="grid gap-3 sm:grid-cols-2">
                        <label class="block text-sm font-semibold">Минимальный процент<UInput :model-value="sector.minPercent ?? 0" type="number" min="-100" max="1000" required class="settings-input" @update:model-value="setCaseNumber(sector, 'minPercent', $event)" /></label>
                        <label class="block text-sm font-semibold">Максимальный процент<UInput :model-value="sector.maxPercent ?? 0" type="number" min="-100" max="1000" required class="settings-input" @update:model-value="setCaseNumber(sector, 'maxPercent', $event)" /></label>
                        <p class="text-sm text-muted sm:col-span-2">Игроку случайно выпадает процент из диапазона; итог — этот процент от его текущего баланса. Отрицательные значения списывают баллы.</p>
                      </div>
                    </div>
                    <button type="button" class="btn-secondary" @click="addCaseSector"><AppIcon name="plus" :size="15" /> Добавить сектор</button>
                  </fieldset>

                  <!-- Аукцион -->
                  <fieldset v-if="stageForm.auction" class="space-y-4 rounded-control border-2 border-divider bg-canvas p-4">
                    <legend class="px-1.5 text-sm font-bold text-navy-700">Аукцион</legend>
                    <div class="grid gap-4 sm:grid-cols-2">
                      <label class="block text-sm font-semibold">Завершение торгов
                        <USelect v-model="stageForm.auction.closeMode" class="mt-1.5" :options="[{ label: 'По таймеру', value: 'TIMED' }, { label: 'Решением ведущего (без таймера)', value: 'HOST' }]" />
                      </label>
                      <label class="block text-sm font-semibold">Повышение шага
                        <USelect v-model="stageForm.auction.stepType" class="mt-1.5" :options="[{ label: 'Линейное', value: 'LINEAR' }, { label: 'Экспоненциальное (шаг удваивается)', value: 'EXPONENTIAL' }]" />
                      </label>
                      <label class="block text-sm font-semibold">Минимальный шаг<UInput v-model.number="stageForm.auction.minimumStep" type="number" min="1" max="1000000" required class="settings-input" /></label>
                      <template v-if="stageForm.auction.closeMode === 'TIMED'">
                        <label class="block text-sm font-semibold">Время торгов, сек.<UInput v-model.number="stageForm.auction.seconds" type="number" min="1" max="3600" required class="settings-input" /></label>
                        <label class="block text-sm font-semibold">Продление, если ставка в последние, сек.<UInput v-model.number="stageForm.auction.extensionSeconds" type="number" min="0" max="3600" required class="settings-input" /></label>
                      </template>
                    </div>
                    <ul class="list-disc space-y-1 pl-5 text-sm text-muted">
                      <li>Первая ставка не ниже начальной цены. Каждая следующая — не меньше текущей плюс шаг; лидер может повысить и свою ставку.</li>
                      <li v-if="stageForm.auction.closeMode === 'TIMED'">Ставка в последние указанные секунды продлевает торги на это же время. Ноль отключает продление.</li>
                      <li v-else>Торги закрывает ведущий в любой момент; таймера и продления нет.</li>
                      <li>Ставка не может превышать баланс игрока. Побеждает всегда наибольшая принятая ставка; лот без ставок пропускается.</li>
                    </ul>
                    <div v-for="(lot, lotIndex) in stageForm.auction.lots" :key="lot.id" class="space-y-3 rounded-control border-2 border-divider bg-surface p-4">
                      <div class="flex items-center justify-between gap-2">
                        <span class="text-xs font-bold uppercase tracking-wider text-muted">Лот {{ lotIndex + 1 }}</span>
                        <div class="flex flex-wrap gap-1">
                          <button type="button" class="icon-btn !h-9 !w-9" :disabled="lotIndex === 0" aria-label="Переместить лот выше" @click="stageForm.auction.lots.splice(lotIndex - 1, 0, stageForm.auction.lots.splice(lotIndex, 1)[0]!)"><AppIcon name="chevron-up" :size="14" /></button>
                          <button type="button" class="icon-btn !h-9 !w-9" :disabled="lotIndex === stageForm.auction.lots.length - 1" aria-label="Переместить лот ниже" @click="stageForm.auction.lots.splice(lotIndex + 1, 0, stageForm.auction.lots.splice(lotIndex, 1)[0]!)"><AppIcon name="chevron-down" :size="14" /></button>
                          <button type="button" class="icon-btn !h-9 !w-9 hover:!border-danger/40 hover:!text-danger" aria-label="Удалить лот" @click="stageForm.auction.lots.splice(lotIndex, 1)"><AppIcon name="trash" :size="15" /></button>
                        </div>
                      </div>
                      <div class="grid gap-3 sm:grid-cols-2">
                        <label class="block text-sm font-semibold sm:col-span-2">Название лота<UInput v-model="lot.title" maxlength="200" placeholder="Например, «Ужин с ведущим»" class="settings-input" /></label>
                        <label class="block text-sm font-semibold sm:col-span-2">Описание<UTextarea v-model="lot.description" maxlength="1000" class="settings-input" /></label>
                        <label class="block text-sm font-semibold sm:col-span-2">Награда или эффект<UInput v-model="lot.reward" maxlength="500" placeholder="Что получит победитель" class="settings-input" /></label>
                        <label class="block text-sm font-semibold">Начальная цена<UInput v-model.number="lot.startPrice" type="number" min="0" max="1000000000" required class="settings-input" /></label>
                        <MediaUpload class="sm:col-span-2" :path="`/api/events/${route.params.id}/images`" :image-id="lot.imageId" @update:image-id="lot.imageId = $event" />
                      </div>
                    </div>
                    <button type="button" class="btn-secondary" @click="addAuctionLot"><AppIcon name="plus" :size="15" /> Добавить лот</button>
                  </fieldset>

                  <div class="flex flex-wrap items-center gap-3">
                    <button type="submit" class="btn-primary" :disabled="pending">Сохранить настройки</button>
                    <button v-if="stageDirty" type="button" class="btn-ghost" @click="resetStageForm(stage)">Отменить изменения</button>
                    <p class="text-sm font-semibold" :class="error && stageDirty ? 'text-danger' : 'text-muted'" :role="error && stageDirty ? 'alert' : 'status'">{{ error && stageDirty ? error : stageDirty ? 'Ожидаем сохранения изменений…' : 'Настройки сохранены.' }}</p>
                  </div>
                </form>

                <div class="flex flex-wrap items-center justify-between gap-2 border-t-2 border-dashed border-divider pt-4">
                  <button type="button" class="btn-ghost !text-danger" :disabled="pending" @click="requestRemoveStage(stage)">
                    <AppIcon name="trash" :size="15" /> Удалить этап
                  </button>
                  <button type="button" class="btn-ghost" @click="closeStageSettings">Свернуть настройки</button>
                </div>
              </div>
            </li>

            <li class="flex items-center gap-3 rounded-control border-2 border-dashed border-divider bg-surface px-4 py-3 text-sm font-semibold text-muted">
              <span class="grid h-9 w-9 shrink-0 place-items-center rounded-lg bg-raised text-teal-700" aria-hidden="true"><AppIcon name="list" :size="16" /></span>
              <span>Результаты</span>
              <span class="text-xs font-normal">— итоговый рейтинг и победители</span>
            </li>
          </ol>
        </fieldset>

        <!-- Добавление этапа -->
        <section v-if="!localMode" class="retro-panel mt-6" aria-labelledby="add-stage-heading">
          <h2 id="add-stage-heading" class="heading-display text-xl">Добавить этап</h2>
          <p class="mt-1 text-sm leading-6 text-muted">Новый этап встанет в конец сценария. После добавления откройте его настройки, чтобы задать правила.</p>

          <div class="mt-4 rounded-control border-2 border-dashed border-divider bg-canvas p-4">
            <button
              type="button"
              class="btn-secondary w-full !justify-between"
              :disabled="pending || stageDirty"
              :aria-expanded="adding"
              @click="toggleCollections"
            >
              <span class="inline-flex items-center gap-2"><AppIcon name="cards" :size="16" /> Из коллекции: викторина или «Своя игра»</span>
              <AppIcon :name="adding ? 'chevron-up' : 'chevron-down'" :size="15" />
            </button>
            <div v-if="adding" class="mt-3">
              <p v-if="loadingCollections" class="flex items-center gap-2 text-sm text-muted" role="status"><span class="skeleton h-4 w-4 !rounded-full" /> Загружаем коллекции…</p>
              <div v-else-if="collectionsError" class="flex flex-wrap items-center gap-2 text-sm font-semibold text-danger" role="alert">
                <span>{{ collectionsError }}</span>
                <button type="button" class="btn-secondary !min-h-9 !px-3 !py-1.5" @click="loadCollections">Повторить</button>
              </div>
              <p v-else-if="!availableCollections.length" class="text-sm text-muted">{{ collections.length ? 'Все доступные игровые коллекции уже добавлены в сценарий.' : 'У вас пока нет игровых коллекций. Создайте коллекцию на вкладке «Мои карточки».' }}</p>
              <ul v-else class="grid gap-2 sm:grid-cols-2" aria-label="Доступные игровые коллекции">
                <li v-for="deck in availableCollections" :key="deck.id">
                  <button
                    type="button"
                    class="flex min-h-11 w-full items-center gap-2.5 rounded-control border-2 border-divider bg-surface px-3 py-2.5 text-left text-sm font-semibold transition-all duration-150 hover:-translate-y-0.5 hover:border-teal-400 hover:bg-teal-50 hover:shadow-retro-sm focus-visible:outline focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-focus disabled:pointer-events-none disabled:opacity-50"
                    :disabled="pending || categoryLoading"
                    @click="addCollection(deck.id)"
                  >
                    <span class="grid h-8 w-8 shrink-0 place-items-center rounded-lg bg-raised text-teal-700" aria-hidden="true"><AppIcon name="plus" :size="14" /></span>
                    <span class="min-w-0 flex-1 break-words">{{ deck.title }}</span>
                    <StatusBadge :tone="deck.type === 'JEOPARDY' ? 'terracotta' : 'teal'">{{ deck.type === 'JEOPARDY' ? 'Своя игра' : 'Викторина' }}</StatusBadge>
                  </button>
                </li>
              </ul>
            </div>
          </div>

          <div class="mt-3 grid gap-3 sm:grid-cols-2">
            <button type="button" class="group flex min-h-16 items-center gap-3 rounded-control border-2 border-divider bg-surface p-4 text-left transition-all duration-150 hover:-translate-y-0.5 hover:border-orange-400 hover:bg-orange-50 hover:shadow-retro focus-visible:outline focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-focus disabled:pointer-events-none disabled:opacity-50" :disabled="pending || stageDirty" @click="addMarket">
              <span class="grid h-10 w-10 shrink-0 place-items-center rounded-xl border-2 border-orange-200 bg-orange-50 text-orange-700 transition-transform group-hover:rotate-6" aria-hidden="true"><AppIcon name="chart" :size="18" /></span>
              <span class="min-w-0"><span class="block font-bold">Рынок прогнозов</span><span class="block text-sm text-muted">Ставки на два исхода</span></span>
            </button>
            <button type="button" class="group flex min-h-16 items-center gap-3 rounded-control border-2 border-divider bg-surface p-4 text-left transition-all duration-150 hover:-translate-y-0.5 hover:border-teal-400 hover:bg-teal-50 hover:shadow-retro focus-visible:outline focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-focus disabled:pointer-events-none disabled:opacity-50" :disabled="pending || stageDirty" @click="addAuction">
              <span class="grid h-10 w-10 shrink-0 place-items-center rounded-xl border-2 border-navy-200 bg-navy-50 text-navy-700 transition-transform group-hover:-rotate-6" aria-hidden="true"><AppIcon name="coins" :size="18" /></span>
              <span class="min-w-0"><span class="block font-bold">Аукцион</span><span class="block text-sm text-muted">Лоты и повышение ставок</span></span>
            </button>
            <button type="button" class="group flex min-h-16 items-center gap-3 rounded-control border-2 border-divider bg-surface p-4 text-left transition-all duration-150 hover:-translate-y-0.5 hover:border-sage-500 hover:bg-sage-50 hover:shadow-retro focus-visible:outline focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-focus disabled:pointer-events-none disabled:opacity-50" :disabled="pending || stageDirty" @click="addRoulette">
              <span class="grid h-10 w-10 shrink-0 place-items-center rounded-xl border-2 border-sage-300 bg-sage-50 text-sage-800 transition-transform group-hover:rotate-6" aria-hidden="true"><AppIcon name="sync" :size="18" /></span>
              <span class="min-w-0"><span class="block font-bold">Рулетка</span><span class="block text-sm text-muted">Ставки и колесо 0–36</span></span>
            </button>
            <button type="button" class="group flex min-h-16 items-center gap-3 rounded-control border-2 border-divider bg-surface p-4 text-left transition-all duration-150 hover:-translate-y-0.5 hover:border-terracotta-400 hover:bg-terracotta-50 hover:shadow-retro focus-visible:outline focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-focus disabled:pointer-events-none disabled:opacity-50" :disabled="pending || stageDirty" @click="addCase">
              <span class="grid h-10 w-10 shrink-0 place-items-center rounded-xl border-2 border-terracotta-200 bg-terracotta-50 text-terracotta-700 transition-transform group-hover:-rotate-6" aria-hidden="true"><AppIcon name="help" :size="18" /></span>
              <span class="min-w-0"><span class="block font-bold">Кейс</span><span class="block text-sm text-muted">Случайные секторы и эффекты</span></span>
            </button>
          </div>
        </section>
      </section>
    </main>
  </div>
</template>

<style scoped>
.settings-input {
  @apply mt-1 block min-h-11 w-full rounded-control border-2 border-divider bg-surface px-3 py-2 text-[15px] leading-5 text-content transition-colors placeholder:text-muted focus-visible:border-teal-500 focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-teal-500/35;
}
</style>
