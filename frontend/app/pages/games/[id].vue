<script setup lang="ts">
import AppIcon from '~/components/base/AppIcon.vue'
import BlocksView from '~/components/content/BlocksView.vue'
import { cardToDoc, splitDoc } from '~/utils/content/richText'
import type { Card, ContentBlock } from '~/types/content/card'
import MediaUpload from '~/components/content/MediaUpload.vue'
import AppHeader from '~/components/workspace/AppHeader.vue'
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
  if (pending.value || error.value) return
  settingsTimer = setTimeout(() => {
    if (pending.value || error.value) return
    if (stageDirty.value) void saveStageSettings(false)
    else if (gameSettingsDirty.value) void saveGameSettings(false)
  }, 900)
}
watch(stageForm, scheduleSettingsSave, { deep: true })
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
    stage = { id: crypto.randomUUID(), type: 'JEOPARDY', title: deck.title, deckId, jeopardy: { seconds: 30, wrongPenalty: null, categories: [] } }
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
  const stage: GameStage = { id: crypto.randomUUID(), type: 'MARKET', title: 'Рынок прогнозов', market: { question: '', outcomeA: 'Да', outcomeB: 'Нет', seconds: 60, minBet: 0, maxBet: 1000, allowChange: false, showPool: true, noWinners: 'NONE', noWinnersAmount: 0, noBets: 'NONE', noBetsAmount: 0 } }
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
async function saveStageSettings(close = true) {
  if (!game.value || !stageForm.value) return
  const form = stageForm.value
  const numeric = form.quiz ? [form.quiz.seconds, form.quiz.points, form.quiz.speedBonus, form.quiz.wrongPenalty] : form.market ? [form.market.seconds, form.market.minBet, form.market.maxBet, form.market.noWinnersAmount, form.market.noBetsAmount] : []
  if (form.roulette && (!Number.isInteger(form.roulette.seconds) || form.roulette.seconds < 1 || form.roulette.seconds > 3600 || !Number.isInteger(form.roulette.minBet) || !Number.isInteger(form.roulette.maxBet) || form.roulette.minBet < 1 || form.roulette.maxBet > 1000000 || form.roulette.maxBet < form.roulette.minBet || form.roulette.weights.length !== 37 || form.roulette.weights.some(value => !Number.isInteger(value) || value < 0 || value > 1000000) || !form.roulette.weights.some(value => value > 0) || form.roulette.multipliers.length !== 5 || form.roulette.multipliers.some(value => !Number.isFinite(value) || value < 0 || value > 1000 || Math.abs(value * 100 - Math.round(value * 100)) > 1e-7))) { if (close) error.value = 'Проверьте время, ставки, веса и коэффициенты рулетки.'; return }
  if (form.caseSettings && (!['AUTO', 'HOST'].includes(form.caseSettings.launchMode) || !form.caseSettings.sectors.length || form.caseSettings.sectors.length > 50 || form.caseSettings.sectors.some(sector => typeof sector.title !== 'string' || !sector.title.trim() || sector.title.length > 200 || !Number.isInteger(sector.weight) || sector.weight < 0 || sector.weight > 1000000 || (sector.kind === 'POINTS' ? !Number.isInteger(sector.amount) || sector.amount! < -1000000000 || sector.amount! > 1000000000 : sector.kind === 'PERCENT' ? !Number.isInteger(sector.minPercent) || !Number.isInteger(sector.maxPercent) || sector.minPercent! < -100 || sector.maxPercent! > 1000 || sector.minPercent! > sector.maxPercent! : true)) || !form.caseSettings.sectors.some(sector => sector.weight > 0))) { if (close) error.value = 'Проверьте режим запуска, названия, веса и эффекты секторов кейса.'; return }
  if (form.auction && (!Number.isInteger(form.auction.seconds) || form.auction.seconds < 1 || form.auction.seconds > 3600 || !Number.isInteger(form.auction.minimumStep) || form.auction.minimumStep < 1 || form.auction.minimumStep > 1000000 || !Number.isInteger(form.auction.extensionSeconds) || form.auction.extensionSeconds < 0 || form.auction.extensionSeconds > 3600 || form.auction.lots.some(lot => !Number.isInteger(lot.startPrice) || lot.startPrice < 0 || lot.startPrice > 1000000000))) { if (close) error.value = 'Проверьте время торгов, шаг, продление и начальные цены лотов.'; return }
  if (form.jeopardy && (!Number.isInteger(form.jeopardy.seconds) || form.jeopardy.seconds < 1 || form.jeopardy.seconds > 3600 || (form.jeopardy.wrongPenalty !== null && (!Number.isInteger(form.jeopardy.wrongPenalty) || form.jeopardy.wrongPenalty < 0 || form.jeopardy.wrongPenalty > 1000000)) || !Number.isInteger(form.jeopardy.manualBonusPercent ?? 100) || (form.jeopardy.manualBonusPercent ?? 100) < 100 || (form.jeopardy.manualBonusPercent ?? 100) > 1000)) { if (close) error.value = 'Проверьте время, штраф и коэффициент ответа.'; return }
  if (numeric.some(value => !Number.isInteger(value) || value < 0 || value > 1000000) || (form.quiz && (form.quiz.seconds < 1 || form.quiz.seconds > 3600)) || (form.market && (form.market.seconds < 1 || form.market.seconds > 3600 || form.market.minBet > form.market.maxBet))) { if (close) error.value = 'Проверьте время и диапазон ставок или баллов.'; return }
  if (await save({ ...game.value, stages: game.value.stages.map(stage => stage.id === form.id ? form : stage) })) {
    const saved = serverGame.value?.stages.find(stage => stage.id === form.id)
    if (close) { stageForm.value = undefined; editingStage.value = undefined }
    else if (saved) stageForm.value = JSON.parse(JSON.stringify(saved)) as GameStage
  }
}

async function removeStage(id: string) {
  if (!game.value) return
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
</script>

<template>
  <div>
    <AppHeader hide-collections />
    <main class="mx-auto max-w-[1312px] px-4 pb-12 pt-6 sm:px-8 lg:px-16">
      <div class="flex flex-wrap items-center justify-between gap-2 border-b border-divider pb-4">
        <NuxtLink to="/" aria-label="Вернуться в рабочее пространство" class="editor-control">
          <AppIcon name="arrow-left" :size="18" />
        </NuxtLink>
      </div>

      <p v-if="error || listError" class="mx-auto mt-4 max-w-3xl text-danger" role="alert">{{ error || listError }}</p>
      <p v-if="pending" class="mx-auto mt-4 max-w-3xl text-muted" role="status">Выполняем запрос…</p>
      <button v-if="error && !localMode" type="button" class="editor-control" :disabled="pending" @click="discardAndReload">Отбросить несохранённые изменения и обновить</button>
      <p v-if="ready && !game && !pending && !error" class="mt-8 text-center text-muted">Черновик игры не найден.</p>
      <section v-if="game" class="mx-auto mt-6 max-w-3xl" aria-labelledby="game-title">
        <h1 id="game-title" class="break-words text-center text-3xl font-semibold">
          <UInput v-if="renaming" v-model="title" autofocus maxlength="200" aria-label="Название игры" class="w-full rounded-control border border-divider bg-canvas px-3 py-2 text-center focus-visible:outline focus-visible:outline-2 focus-visible:outline-focus" @update:model-value="scheduleRename" @blur="renameGame" @keydown.enter.prevent="renameGame" @keydown.esc="renaming = false" />
          <button v-else-if="!localMode" type="button" class="min-h-11 rounded-control px-2 hover:text-link focus-visible:outline focus-visible:outline-2 focus-visible:outline-focus" aria-label="Изменить название игры" @click="toggleRename">{{ game.title }}</button>
          <span v-else>{{ game.title }}</span>
        </h1>
        <p class="mt-3 text-center text-sm text-muted">Соберите сценарий, затем откройте лобби и пригласите игроков.</p>
        <p class="mb-6 mt-2 text-center text-sm text-muted" role="status">{{ localMode ? 'Локальный черновик доступен только в этом браузере.' : pending ? 'Сохраняем изменения…' : stageDirty || gameSettingsDirty || (renaming && serverGame && title.trim() !== serverGame.title) ? 'Есть несохранённые изменения.' : 'Изменения сохранены.' }}</p>
        <div v-if="localMode" class="mb-4"><button type="button" class="editor-control" :disabled="pending || loadingCollections" @click="transfer">Перенести на сервер</button><p class="text-sm text-muted">Локальная запись удалится только после подтверждения переноса. Недоступные коллекции сохранятся как ссылки: их можно заменить после переноса.</p></div>
        <div v-else class="mb-6 flex flex-wrap items-center justify-center gap-3"><button type="button" class="inline-flex min-h-11 items-center gap-2 rounded-control bg-brand-primary px-5 font-semibold hover:bg-brand-primary-hover focus-visible:outline focus-visible:outline-2 focus-visible:outline-focus disabled:opacity-50" :disabled="pending" @click="openLobby"><AppIcon name="play" :size="16" /> Играть</button></div>
        <div v-if="!localMode" class="mb-4">
          <button type="button" :disabled="pending" class="editor-control" :aria-expanded="gameSettingsOpen" @click="showGameSettings"><AppIcon name="settings" :size="16" /> Общие настройки</button>
          <form v-if="gameSettingsOpen" class="mt-2 space-y-3 rounded-control bg-surface p-4" @submit.prevent="saveGameSettings()">
            <fieldset class="space-y-3 rounded-control border border-divider p-3"><legend class="px-1 font-semibold">Баллы</legend>
            <label class="block">Начальный баланс игрока<UInput v-model.number="initialBalance" class="settings-input" type="number" min="0" max="1000000" :disabled="pending" required /></label>
            <p class="text-sm text-muted">Начальное количество баллов каждого игрока.</p>
            </fieldset>
            <fieldset class="space-y-3 rounded-control border border-divider p-3"><legend class="px-1 font-semibold">Переход между вопросами</legend>
            <label class="flex min-h-11 items-center gap-2"><UCheckbox v-model="transitionEnabled" :disabled="pending" /> Автоматически переходить после результата</label>
            <label class="block">Время показа результата, сек.<UInput v-model.number="transitionDelay" class="settings-input" type="number" min="3" max="120" :disabled="pending" required /></label>
            <p class="text-sm text-muted">Ведущий сможет изменить настройку в лобби и во время игры.</p>
            </fieldset>
            <fieldset class="space-y-3 rounded-control border border-divider p-3" :disabled="pending">
              <legend class="px-1 font-semibold">Динамический баланс</legend>
              <label class="flex min-h-11 items-center gap-2"><UCheckbox v-model="dynamicBalance.enabled" /> Включить модификаторы награды по месту</label>
              <template v-if="dynamicBalance.enabled">
                <p class="text-sm text-muted">Проценты применяются к положительной награде; позиции определяются до раунда.</p>
                <label v-for="(_, index) in dynamicBalance.leaderPenalties" :key="`leader-${index}`" class="block">Снижение награды за место {{ index + 1 }}, %<UInput v-model.number="dynamicBalance.leaderPenalties[index]" type="number" min="0" max="100" required class="settings-input" /></label>
                <label v-for="(_, index) in dynamicBalance.trailingBonuses" :key="`trailing-${index}`" class="block">Бонус за место {{ index + 1 }} с конца, %<UInput v-model.number="dynamicBalance.trailingBonuses[index]" type="number" min="0" max="100" required class="settings-input" /></label>
              </template>
              <label class="flex min-h-11 items-center gap-2"><UCheckbox v-model="dynamicBalance.reductionEnabled" /> Бросать кубик для лидера при большом отрыве</label>
              <template v-if="dynamicBalance.reductionEnabled"><label class="block">Порог отрыва от второго места, %<UInput v-model.number="dynamicBalance.leadThresholdPercent" type="number" min="0" max="1000000000" required class="settings-input" /></label><p class="text-sm text-muted">Отрыв считается относительно положительного баланса второго игрока; при ничьей или неположительном балансе второго места броска нет.</p><label class="block">Число граней из шести, при которых баланс уменьшается вдвое<UInput v-model.number="dynamicBalance.reductionFaces" type="number" min="1" max="6" required class="settings-input" /></label></template>
            </fieldset>
            <p class="text-sm text-muted" role="status">{{ gameSettingsDirty ? 'Ожидаем сохранения изменений…' : 'Настройки сохранены.' }}</p>
            <button v-if="gameSettingsDirty" type="button" :disabled="pending" class="editor-control ml-2" @click="initialBalance = serverGame?.initialBalance ?? 0; transitionEnabled = serverGame?.transition?.enabled ?? false; transitionDelay = serverGame?.transition?.delay ?? 10; dynamicBalance = JSON.parse(JSON.stringify(serverGame?.dynamicBalance ?? defaultDynamicBalance()))">Отменить изменения</button>
          </form>
        </div>
        <details v-if="localMode" class="mb-4"><summary>Показать исходные данные черновика</summary><pre class="whitespace-pre-wrap break-all">{{ JSON.stringify(localGame, null, 2) }}</pre></details>
        <fieldset :disabled="pending || localMode">
        <ol class="space-y-2">
          <li class="stage-row"><AppIcon name="user" :size="18" class="text-link" /> Лобби</li>
          <li
            v-for="(stage, index) in stages" :key="stage.id" class="rounded-control bg-surface"
            :class="{ 'outline outline-2 outline-link': dropTarget === stage.id, 'opacity-50': dragging === stage.id }"
            @dragover="dragOver(stage.id, $event)" @drop="drop(stage.id, $event)">
            <div class="stage-row">
              <span
                class="grid h-11 w-11 shrink-0 cursor-grab place-items-center text-muted active:cursor-grabbing" draggable="true"
                title="Перетащить коллекцию" @dragstart="startDrag(stage.id, $event)" @dragend="endDrag">
                <AppIcon name="grip" :size="16" />
              </span>
              <AppIcon name="help" :size="18" class="shrink-0 text-link" />
              <span class="min-w-0 flex-1 break-words">{{ stage.type === 'MARKET' ? stage.market?.question || stage.title : collectionsById.get(stage.deckId ?? '')?.title ?? stage.title }} <span v-if="stage.type === 'MARKET'"> · Рынок прогнозов</span><span v-else-if="stage.type === 'JEOPARDY'"> · Своя игра</span><span v-else-if="stage.type === 'CASE'"> · Кейс</span><span v-else-if="stage.type !== 'QUIZ'">(неподдерживаемый тип: {{ stage.type }})</span><span v-else-if="!stage.deckId"> (коллекция не выбрана)</span><span v-else-if="deckStatuses[stage.deckId] === 'unavailable'"> (коллекция недоступна)</span><span v-else-if="deckStatuses[stage.deckId] === 'unknown'"> (не удалось проверить доступ к коллекции)</span><span v-else-if="deckStatuses[stage.deckId] === 'checking'"> (проверяем доступ)</span></span>
              <button type="button" class="editor-control disabled:opacity-40" :disabled="index === 0 || stageDirty" :aria-label="`Переместить выше: ${stage.title}`" @click="moveStage(stage.id, stages[index - 1]?.id)"><AppIcon name="chevron-up" :size="14" /></button>
              <button type="button" class="editor-control disabled:opacity-40" :disabled="index === stages.length - 1 || stageDirty" :aria-label="`Переместить ниже: ${stage.title}`" @click="moveStage(stage.id, stages[index + 1]?.id)"><AppIcon name="chevron-down" :size="14" /></button>
              <button type="button" class="editor-control" :aria-label="`Настройки этапа «${stage.title}»`" :aria-expanded="editingStage === stage.id" @click="editStage(stage)"><AppIcon name="settings" :size="16" /></button>
              <button type="button" class="editor-control text-danger" :disabled="stageDirty" :aria-label="`Удалить этап «${stage.title}»`" @click="stageToRemove = stage"><AppIcon name="delete" :size="16" /></button>
            </div>
            <div v-if="editingStage === stage.id && stageForm" class="space-y-4 border-t border-divider p-4">
              <NuxtLink v-if="stage.type === 'QUIZ' && collectionsById.has(stage.deckId ?? '')" :to="`/decks/${stage.deckId}`" class="editor-control text-link">Открыть карточки</NuxtLink>
              <p v-else-if="stage.type === 'QUIZ' && stage.deckId" class="text-sm text-warning">{{ deckStatuses[stage.deckId] === 'unavailable' ? 'Коллекция недоступна. Выберите другую или уберите этап.' : 'Коллекции нет в списке ваших коллекций или доступ не проверен.' }}</p>
              <label v-if="!localMode && stage.type === 'QUIZ'" class="block text-sm">Прикрепить или заменить коллекцию
                <USelectMenu class="ml-2" :model-value="stage.deckId ?? ''" :options="collections.filter(item => item.type === 'QUIZ').map(item => ({ label: item.title, value: item.id }))" value-attribute="value" searchable searchable-placeholder="Поиск коллекции" placeholder="Выберите коллекцию" :disabled="stageDirty || loadingCollections || !!collectionsError" @update:model-value="changeCollection(stage.id, $event)" />
              </label>
              <form class="grid gap-3 sm:grid-cols-2" @submit.prevent="saveStageSettings()">
                <template v-if="stageForm.jeopardy">
                  <div class="sm:col-span-2 space-y-3">
                    <p class="text-sm text-muted">Категории и стоимость вопросов задаются в коллекции. Ведущий выбирает вопрос, а право ответа получает первый нажавший «Готов».</p>
                    <NuxtLink v-if="stageForm.deckId" :to="`/decks/${stageForm.deckId}`" class="text-link underline">Редактировать категории и карточки</NuxtLink>
                    <label class="block">Время приёма готовности, сек.<UInput v-model.number="stageForm.jeopardy.seconds" type="number" min="1" max="3600" required class="settings-input" /></label>
                    <p class="text-muted">Карточки с вариантами проверяются автоматически, карточки без вариантов оценивает ведущий.</p>
                    <label class="block">Начисление за устный ответ, % от стоимости<UInput v-model.number="stageForm.jeopardy.manualBonusPercent" type="number" min="100" max="1000" required class="settings-input" /></label>
                    <label class="flex min-h-11 items-center gap-2"><UCheckbox :model-value="stageForm.jeopardy.wrongPenalty === null" @update:model-value="stageForm.jeopardy.wrongPenalty = $event ? null : 0" /> Штраф равен стоимости вопроса</label>
                    <label v-if="stageForm.jeopardy.wrongPenalty !== null" class="block">Фиксированный штраф за неверный ответ<UInput v-model.number="stageForm.jeopardy.wrongPenalty" type="number" min="0" max="1000000" required class="settings-input" /></label>
                    <p class="text-sm text-muted">Ноль отключает штраф.</p>
                    <template v-if="!stageForm.deckId">
                    <p class="text-warning">Это прежний формат поля. Добавьте коллекцию «Своя игра», чтобы управлять категориями в редакторе карточек.</p>
                    <p v-if="collectionsError" class="text-danger" role="alert">{{ collectionsError }} <button type="button" class="underline" @click="loadCollections">Повторить</button></p>
                    <div v-for="(category, categoryIndex) in stageForm.jeopardy.categories" :key="category.id" class="rounded-control border border-divider p-3">
                      <label class="block">Название категории<UInput v-model="category.title" maxlength="200" required class="settings-input" /></label>
                      <p class="mt-2 text-sm text-muted">Коллекция: {{ collectionsById.get(category.deckId)?.title ?? category.deckId }}</p>
                      <div v-for="price in category.prices" :key="price.cardId" class="mt-3 rounded-control border border-divider p-3">
                        <BlocksView v-if="categoryQuestion(category.deckId, price.cardId)" :blocks="categoryQuestion(category.deckId, price.cardId)!" />
                        <p v-else class="text-sm text-muted">{{ categoryCardErrors[category.deckId] ? 'Коллекция недоступна.' : categoryCards[category.deckId] ? 'Вопрос недоступен для предпросмотра.' : 'Загружаем вопрос…' }} Идентификатор: {{ price.cardId }}</p>
                        <label class="block">Стоимость вопроса<UInput v-model.number="price.points" type="number" min="1" max="1000000" required class="settings-input" /></label>
                      </div>
                      <button type="button" class="editor-control" :disabled="categoryIndex === 0" @click="moveCategory(categoryIndex, -1)">Переместить выше</button>
                      <button type="button" class="editor-control" :disabled="categoryIndex === stageForm.jeopardy.categories.length - 1" @click="moveCategory(categoryIndex, 1)">Переместить ниже</button>
                      <button type="button" class="editor-control text-danger" @click="stageForm.jeopardy.categories.splice(categoryIndex, 1)">Убрать категорию</button>
                    </div>
                    <div><p>Коллекция для новой категории</p><UButton type="button" variant="outline" :disabled="loadingCollections || categoryLoading" @click="categoryPickerOpen = true">{{ collectionsById.get(categoryDeck)?.title ?? 'Найти коллекцию' }}</UButton></div>
                    <UModal v-model="categoryPickerOpen"><div class="bg-surface p-5 text-content"><h2 class="text-xl font-semibold">Выберите коллекцию</h2><UInput v-model="categorySearch" autofocus class="mt-4" aria-label="Поиск коллекции" placeholder="Поиск по названию" /><p v-if="!matchedCategoryDecks.length" class="mt-4 text-muted">Коллекции не найдены.</p><ul v-else class="mt-3 max-h-80 space-y-1 overflow-y-auto"><li v-for="deck in matchedCategoryDecks" :key="deck.id"><UButton type="button" variant="ghost" block class="justify-start text-left" @click="categoryDeck = deck.id; categoryPickerOpen = false">{{ deck.title }}</UButton></li></ul><p v-if="matchedCategoryDecks.length === 50" class="mt-3 text-sm text-muted">Показаны первые 50 результатов. Уточните поиск.</p></div></UModal>
                    <button type="button" class="editor-control" :disabled="!categoryDeck || categoryLoading || !!collectionsError" @click="addCategory">{{ categoryLoading ? 'Загружаем карточки…' : 'Добавить категорию' }}</button>
                    </template>
                  </div>
                </template>
                <template v-if="stageForm.quiz">
                  <label>Время ответа, сек.<UInput v-model.number="stageForm.quiz.seconds" class="settings-input" type="number" min="1" max="3600" required /></label>
                  <label>Баллы за верный ответ<UInput v-model.number="stageForm.quiz.points" class="settings-input" type="number" min="0" max="1000000" required /></label>
                  <label>Максимальный бонус за скорость<UInput v-model.number="stageForm.quiz.speedBonus" class="settings-input" type="number" min="0" max="1000000" required /></label>
                  <label>Штраф за неверный ответ<UInput v-model.number="stageForm.quiz.wrongPenalty" class="settings-input" type="number" min="0" max="1000000" required /></label>
                  <p class="text-sm text-muted sm:col-span-2">Предусмотрено линейное уменьшение бонуса от максимума до нуля за отведённое время. Время и начисления рассчитывает сервер.</p>
                </template>
                <template v-if="stageForm.market">
                  <label class="sm:col-span-2">Событие<UTextarea v-model="stageForm.market.question" class="settings-input" maxlength="500" rows="2" placeholder="Утонет ли Губка Боб?" /></label>
                  <MediaUpload class="sm:col-span-2" :path="`/api/events/${route.params.id}/images`" :image-id="stageForm.market.imageId" @update:image-id="stageForm.market.imageId = $event" />
                  <label>Первый исход<UInput v-model="stageForm.market.outcomeA" class="settings-input" maxlength="200" /></label>
                  <label>Второй исход<UInput v-model="stageForm.market.outcomeB" class="settings-input" maxlength="200" /></label>
                  <label>Время ставок, сек.<UInput v-model.number="stageForm.market.seconds" class="settings-input" type="number" min="1" max="3600" required /></label>
                  <label>Минимальная ставка<UInput v-model.number="stageForm.market.minBet" class="settings-input" type="number" min="0" max="1000000" required /></label>
                  <label>Максимальная ставка<UInput v-model.number="stageForm.market.maxBet" class="settings-input" type="number" min="0" max="1000000" required /></label>
                  <label class="flex min-h-11 items-center gap-2"><UCheckbox v-model="stageForm.market.allowChange" /> Разрешить изменение ставки до закрытия</label>
                  <label class="flex min-h-11 items-center gap-2"><UCheckbox v-model="stageForm.market.showPool" /> Показывать банк ставок</label>
                  <label>Если никто не угадал<USelect v-model="stageForm.market.noWinners" :options="[{ label: 'Ничего не начислять', value: 'NONE' }, { label: 'Вернуть ставки', value: 'RETURN' }, { label: 'Начислить всем', value: 'REWARD' }, { label: 'Оштрафовать всех', value: 'PENALTY' }]" /></label>
                  <label v-if="['REWARD', 'PENALTY'].includes(stageForm.market.noWinners)">Сумма на игрока<UInput v-model.number="stageForm.market.noWinnersAmount" class="settings-input" type="number" min="0" max="1000000" required /></label>
                  <label>Если ставок нет<USelect v-model="stageForm.market.noBets" :options="[{ label: 'Ничего не делать', value: 'NONE' }, { label: 'Начислить всем', value: 'REWARD' }, { label: 'Оштрафовать всех', value: 'PENALTY' }]" /></label>
                  <label v-if="stageForm.market.noBets !== 'NONE'">Сумма на игрока<UInput v-model.number="stageForm.market.noBetsAmount" class="settings-input" type="number" min="0" max="1000000" required /></label>
                </template>
                <template v-if="stageForm.roulette">
                  <label>Время ставок, сек.<UInput v-model.number="stageForm.roulette.seconds" type="number" min="1" max="3600" required /></label>
                  <label>Минимальная ставка<UInput v-model.number="stageForm.roulette.minBet" type="number" min="1" max="1000000" required /></label>
                  <label>Максимальная ставка<UInput v-model.number="stageForm.roulette.maxBet" type="number" min="1" max="1000000" required /></label>
                  <fieldset class="space-y-2 sm:col-span-2"><legend class="font-semibold">Коэффициенты выплат с возвратом ставки</legend><label v-for="(label, multiplierIndex) in ['Число', 'Красное', 'Чёрное', 'Чётное', 'Нечётное']" :key="label" class="block">{{ label }}<UInput v-model.number="stageForm.roulette.multipliers[multiplierIndex]" type="number" min="0" max="1000" step="0.01" required /></label></fieldset>
                  <details class="sm:col-span-2"><summary class="min-h-11 cursor-pointer">Веса секторов</summary><p class="text-sm text-muted">Ноль исключает сектор. При равных весах все числа равновероятны.</p><div class="grid grid-cols-3 gap-2 sm:grid-cols-6"><label v-for="(_, number) in stageForm.roulette.weights" :key="number">{{ number }}<UInput v-model.number="stageForm.roulette.weights[number]" type="number" min="0" max="1000000" required /></label></div></details>
                </template>
                <template v-if="stageForm.caseSettings">
                  <label class="sm:col-span-2">Запуск этапа
                    <USelect :model-value="stageForm.caseSettings.launchMode" :options="[{ label: 'Автоматически после отсчёта', value: 'AUTO' }, { label: 'По кнопке ведущего', value: 'HOST' }]" @update:model-value="stageForm.caseSettings.launchMode = $event === 'HOST' ? 'HOST' : 'AUTO'" />
                  </label>
                  <p class="text-sm text-muted sm:col-span-2">У каждого активного игрока свой серверный бросок по весам секторов. Эффект применяется к балансу каждого игрока отдельно; на положительный результат действуют модификаторы динамического баланса. Баланс может стать отрицательным.</p>
                  <div v-for="(sector, sectorIndex) in stageForm.caseSettings.sectors" :key="sector.id" class="space-y-2 rounded-control border border-divider p-3 sm:col-span-2">
                    <label class="block">Название сектора<UInput v-model="sector.title" maxlength="200" placeholder="Например, «Крупный выигрыш»" required /></label>
                    <div class="grid gap-2 sm:grid-cols-3">
                      <label>Вес<UInput v-model.number="sector.weight" type="number" min="0" max="1000000" required /></label>
                      <label>Эффект
                        <USelect :model-value="sector.kind" :options="[{ label: 'Баллы (±)', value: 'POINTS' }, { label: 'Процент от баланса', value: 'PERCENT' }]" @update:model-value="changeCaseKind(sector, String($event))" />
                      </label>
                      <label v-if="sector.kind === 'POINTS'">Баллы (можно минус)<UInput :model-value="sector.amount ?? 0" type="number" min="-1000000000" max="1000000000" required @update:model-value="setCaseNumber(sector, 'amount', $event)" /></label>
                    </div>
                    <div v-if="sector.kind === 'PERCENT'" class="grid gap-2 sm:grid-cols-2">
                      <label>Минимальный процент<UInput :model-value="sector.minPercent ?? 0" type="number" min="-100" max="1000" required @update:model-value="setCaseNumber(sector, 'minPercent', $event)" /></label>
                      <label>Максимальный процент<UInput :model-value="sector.maxPercent ?? 0" type="number" min="-100" max="1000" required @update:model-value="setCaseNumber(sector, 'maxPercent', $event)" /></label>
                      <p class="text-sm text-muted sm:col-span-2">Игроку случайно выпадает процент из диапазона; итог — этот процент от его текущего баланса. Отрицательные значения списывают баллы.</p>
                    </div>
                    <div class="flex flex-wrap gap-2">
                      <button type="button" class="editor-control" :disabled="sectorIndex === 0" @click="moveCaseSector(sectorIndex, -1)">Выше</button>
                      <button type="button" class="editor-control" :disabled="sectorIndex === stageForm.caseSettings.sectors.length - 1" @click="moveCaseSector(sectorIndex, 1)">Ниже</button>
                      <button type="button" class="editor-control text-danger" @click="stageForm.caseSettings.sectors.splice(sectorIndex, 1)">Удалить сектор</button>
                    </div>
                  </div>
                  <button type="button" class="editor-control sm:col-span-2" @click="addCaseSector">Добавить сектор</button>
                </template>
                <template v-if="stageForm.auction">
                  <label>Завершение торгов
                    <USelect v-model="stageForm.auction.closeMode" :options="[{ label: 'По таймеру', value: 'TIMED' }, { label: 'Решением ведущего (без таймера)', value: 'HOST' }]" />
                  </label>
                  <label>Повышение шага
                    <USelect v-model="stageForm.auction.stepType" :options="[{ label: 'Линейное', value: 'LINEAR' }, { label: 'Экспоненциальное (шаг удваивается)', value: 'EXPONENTIAL' }]" />
                  </label>
                  <label>Минимальный шаг<UInput v-model.number="stageForm.auction.minimumStep" type="number" min="1" max="1000000" required /></label>
                  <template v-if="stageForm.auction.closeMode === 'TIMED'">
                    <label>Время торгов, сек.<UInput v-model.number="stageForm.auction.seconds" type="number" min="1" max="3600" required /></label>
                    <label>Продление, если ставка сделана в последние, сек.<UInput v-model.number="stageForm.auction.extensionSeconds" type="number" min="0" max="3600" required /></label>
                  </template>
                  <div class="sm:col-span-2 space-y-1 text-sm text-muted">
                    <p>Первая ставка не ниже начальной цены. Каждая следующая — не меньше текущей плюс шаг; лидер может повысить и свою ставку. Ставка не может превышать баланс игрока.</p>
                    <p v-if="stageForm.auction.closeMode === 'TIMED'">После ставки в последние указанные секунды торги продлеваются на это же время. Ноль отключает продление.</p>
                    <p v-else>Торги закрывает ведущий в любой момент; таймера и продления нет.</p>
                    <p>Побеждает всегда наибольшая принятая ставка. Если ставок не было, лот пропускается.</p>
                  </div>
                  <div v-for="(lot, lotIndex) in stageForm.auction.lots" :key="lot.id" class="space-y-2 border border-divider p-3 sm:col-span-2">
                    <label class="block">Название лота<UInput v-model="lot.title" maxlength="200" placeholder="Например, «Ужин с ведущим»" /></label>
                    <label class="block">Описание<UTextarea v-model="lot.description" maxlength="1000" /></label>
                    <label class="block">Награда или эффект<UInput v-model="lot.reward" maxlength="500" placeholder="Что получит победитель" /></label>
                    <label class="block">Начальная цена<UInput v-model.number="lot.startPrice" type="number" min="0" max="1000000000" required /></label>
                    <MediaUpload :path="`/api/events/${route.params.id}/images`" :image-id="lot.imageId" @update:image-id="lot.imageId = $event" />
                    <div class="flex flex-wrap gap-2">
                      <button type="button" class="editor-control" :disabled="lotIndex === 0" @click="stageForm.auction.lots.splice(lotIndex - 1, 0, stageForm.auction.lots.splice(lotIndex, 1)[0]!)">Выше</button>
                      <button type="button" class="editor-control" :disabled="lotIndex === stageForm.auction.lots.length - 1" @click="stageForm.auction.lots.splice(lotIndex + 1, 0, stageForm.auction.lots.splice(lotIndex, 1)[0]!)">Ниже</button>
                      <button type="button" class="editor-control text-danger" @click="stageForm.auction.lots.splice(lotIndex, 1)">Удалить лот</button>
                    </div>
                  </div>
                  <button type="button" class="editor-control sm:col-span-2" @click="addAuctionLot">Добавить лот</button>
                </template>
                <p class="text-sm text-muted sm:col-span-2" role="status">{{ stageDirty ? 'Ожидаем сохранения изменений…' : 'Настройки сохранены.' }}</p>
                <button v-if="stageDirty" type="button" class="editor-control sm:col-span-2" @click="stageForm = JSON.parse(JSON.stringify(stage))">Отменить изменения настроек</button>
              </form>
              <button type="button" :disabled="stageDirty" class="editor-control text-danger" @click="stageToRemove = stage">Удалить этап</button>
            </div>
          </li>
          <li v-if="stageToRemove" class="rounded-control border border-danger bg-surface p-4" role="group" aria-label="Подтверждение удаления этапа">
            <p>Удалить этап «{{ stageToRemove.title }}» из черновика? Коллекция карточек сохранится. Вернуть этап можно, добавив его заново.</p>
            <button type="button" class="editor-control mt-3 text-danger" :disabled="pending" @click="removeStage(stageToRemove.id)">Удалить этап</button>
            <button type="button" class="editor-control mt-3" :disabled="pending" @click="stageToRemove = undefined">Отмена</button>
          </li>
          <li>
            <button type="button" :disabled="stageDirty" class="editor-control mb-2 w-full justify-start" @click="toggleCollections"><AppIcon name="plus" :size="16" /> Добавить «Свою игру»</button>
            <button type="button" :disabled="stageDirty" class="editor-control mb-2 w-full justify-start" @click="addMarket"><AppIcon name="plus" :size="16" /> Добавить рынок прогнозов</button>
            <button type="button" :disabled="stageDirty" class="editor-control mb-2 w-full justify-start" @click="addRoulette"><AppIcon name="plus" :size="16" /> Добавить рулетку</button>
            <button type="button" :disabled="stageDirty" class="editor-control mb-2 w-full justify-start" @click="addAuction"><AppIcon name="plus" :size="16" /> Добавить аукцион</button>
            <button type="button" :disabled="stageDirty" class="editor-control mb-2 w-full justify-start" @click="addCase"><AppIcon name="plus" :size="16" /> Добавить кейс</button>
            <button type="button" :disabled="stageDirty" class="editor-control w-full justify-start" :aria-expanded="adding" @click="toggleCollections"><AppIcon name="plus" :size="16" /> Добавить коллекцию</button>
            <div v-if="adding" class="mt-2 rounded-control bg-surface p-3">
              <p v-if="loadingCollections" class="text-sm text-muted" role="status">Загружаем коллекции…</p>
              <div v-else-if="collectionsError" class="flex flex-wrap items-center gap-2">
                <p class="text-sm text-danger" role="alert">{{ collectionsError }}</p>
                <button type="button" class="editor-control" @click="loadCollections">Повторить</button>
              </div>
              <p v-else-if="!availableCollections.length" class="text-sm text-muted">{{ collections.length ? 'Все доступные коллекции уже добавлены.' : 'У вас пока нет игровых коллекций.' }}</p>
              <ul v-else class="space-y-2" aria-label="Игровые коллекции">
                <li v-for="deck in availableCollections" :key="deck.id">
                  <button type="button" class="editor-control w-full justify-start text-left" :disabled="pending || categoryLoading" @click="addCollection(deck.id)">
                    <AppIcon name="plus" :size="14" class="shrink-0" />
                    <span class="min-w-0 break-words">{{ deck.title }} · {{ deck.type === 'JEOPARDY' ? 'Своя игра' : 'Викторина' }}</span>
                  </button>
                </li>
              </ul>
            </div>
          </li>
          <li class="stage-row"><AppIcon name="list" :size="18" class="text-link" /> Результаты</li>
        </ol>
        </fieldset>
      </section>
    </main>
  </div>
</template>

<style scoped>
.editor-control {
  @apply inline-flex min-h-11 min-w-11 items-center justify-center gap-2 rounded-control bg-raised px-3 text-sm text-content focus-visible:outline focus-visible:outline-2 focus-visible:outline-focus;
}
.editor-control:not(:disabled):hover {
  @apply text-link;
}
.stage-row {
  @apply flex min-h-14 items-center gap-2 rounded-control bg-surface px-3 py-1.5;
}
.settings-input {
  @apply mt-1 block min-h-11 w-full rounded-control border border-divider bg-canvas px-3 py-2 focus-visible:outline focus-visible:outline-2 focus-visible:outline-focus;
}
</style>
