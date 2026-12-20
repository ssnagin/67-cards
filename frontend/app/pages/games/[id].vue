<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import AppIcon from '~/components/base/AppIcon.vue'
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
import { useOpenLobby } from '~/composables/content/useOpenLobby'
import { gameError, useGameDrafts } from '~/composables/content/useGameDrafts'
import type { GameStage, DynamicBalance } from '~/types/content/game'
import auth from '~/middleware/auth/auth'
import { createAuctionStage, createCaseStage, createJeopardyStage, createMarketStage, createQuizStage, createRouletteStage, defaultDynamicBalance } from '~/utils/game-editor/stageFactories'
import { moveItem } from '~/utils/game-editor/stageOrder'
import { validStages } from '~/utils/game-editor/legacyGame'
import { deepEqualJson, normalizeStageForSave } from '~/utils/game-editor/stageNormalization'
import { validateStageSettings } from '~/utils/game-editor/validation/index'
import { validateDynamicBalance, validateGeneralNumbers } from '~/utils/game-editor/gameValidation'
import { useGameDocument } from '~/composables/content/game-editor/useGameDocument'
import { useGameAutosave, type PreparedSave } from '~/composables/content/game-editor/useGameAutosave'
import { useGameCollections } from '~/composables/content/game-editor/useGameCollections'
import { useJeopardyCategories } from '~/composables/content/game-editor/useJeopardyCategories'
import { useGameStageEditor } from '~/composables/content/game-editor/useGameStageEditor'
import { useGameStageOrder } from '~/composables/content/game-editor/useGameStageOrder'
import { useGameLegacyTransfer } from '~/composables/content/game-editor/useGameLegacyTransfer'
import { useGameNavigationGuard } from '~/composables/content/game-editor/useGameNavigationGuard'

definePageMeta({ middleware: auth })
useHead({ title: '67 Cards — Редактор игры' })

const route = useRoute()
const openLobbyWithConfirmation = useOpenLobby()
const { legacy, legacyLoaded, error: listError, removeTransferred, storageKey } = useGameDrafts({ list: false })
const localMode = computed(() => route.query.local === '1')
const localGame = computed(() => legacy.value.find(item => item.id === route.params.id))
const validationError = ref('')
const lobbyError = ref('')
const lobbyPending = ref(false)

const gameDocument = useGameDocument({
  gameId: () => String(route.params.id),
  localMode: () => localMode.value,
  storageKey,
  legacyLoaded,
  hasLegacyDraft: id => legacy.value.some(item => item.id === id),
  onRecoverLegacy: () => recoverLegacyNavigation(),
})

const autosave = useGameAutosave({
  getConfirmed: () => gameDocument.serverGame.value,
  write: payload => gameDocument.write(payload),
})

const game = computed(() => localMode.value ? localGame.value : gameDocument.serverGame.value)
const ready = gameDocument.ready
const stages = computed(() => validStages(game.value?.stages) ? game.value.stages : [])

const {
  collections, collectionsById, availableCollections, deckStatuses,
  loadingCollections, collectionsError, adding, loadCollections, toggleCollections,
} = useGameCollections({ stages: () => stages.value, storageKey })

const {
  stageForm, stageToRemove, editRevision, editingStage, stageDirty,
  editStage, resetStageForm: resetEditorStageForm, closeStageSettings: closeEditorStage,
  requestRemoveStage, cancelRemoveStage, clearForRemovedStage, setForm: setStageForm, resetState: resetStageState,
} = useGameStageEditor({
  getStages: () => gameDocument.serverGame.value?.stages ?? [],
  onError: message => { validationError.value = message },
  onOpenJeopardy: () => { void loadCollections() },
})

const {
  categoryDeck, categoryPickerOpen, categorySearch, categoryCards, categoryCardErrors, categoryLoading,
  moveCategory, removeCategory, addCategory, openCategoryPicker, chooseCategoryDeck,
} = useJeopardyCategories({
  stageForm,
  collectionsById,
  onError: message => { validationError.value = message },
})

const gameSettingsOpen = ref(false)
const initialBalance = ref(0)
const transitionEnabled = ref(false)
const transitionDelay = ref(10)
const dynamicBalance = ref<DynamicBalance>(defaultDynamicBalance())

type SettingsSnapshot = { initialBalance: number; enabled: boolean; delay: number; dynamicBalance: DynamicBalance }
function currentSettingsSnapshot(): SettingsSnapshot {
  return {
    initialBalance: initialBalance.value,
    enabled: transitionEnabled.value,
    delay: transitionDelay.value,
    dynamicBalance: JSON.parse(JSON.stringify(dynamicBalance.value)) as DynamicBalance,
  }
}
function settingsMatch(snapshot: SettingsSnapshot) {
  return initialBalance.value === snapshot.initialBalance
    && transitionEnabled.value === snapshot.enabled
    && transitionDelay.value === snapshot.delay
    && deepEqualJson(dynamicBalance.value, snapshot.dynamicBalance)
}
const gameSettingsDirty = computed(() => {
  const current = gameDocument.serverGame.value
  if (!current) return false
  return initialBalance.value !== current.initialBalance
    || transitionEnabled.value !== (current.transition?.enabled ?? false)
    || transitionDelay.value !== (current.transition?.delay ?? 10)
    || !deepEqualJson(dynamicBalance.value, current.dynamicBalance ?? defaultDynamicBalance())
})

function loadSettingsFromServer() {
  const current = gameDocument.serverGame.value
  if (!current) return
  initialBalance.value = current.initialBalance
  transitionEnabled.value = current.transition?.enabled ?? false
  transitionDelay.value = current.transition?.delay ?? 10
  dynamicBalance.value = JSON.parse(JSON.stringify(current.dynamicBalance ?? defaultDynamicBalance())) as DynamicBalance
}

function showGameSettings() {
  if (!gameDocument.serverGame.value) return
  if (gameSettingsDirty.value) { validationError.value = 'Сначала сохраните общие настройки.'; return }
  if (stageDirty.value) { validationError.value = 'Сначала сохраните настройки этапа.'; return }
  loadSettingsFromServer()
  gameSettingsOpen.value = !gameSettingsOpen.value
}

function prepareSettingsSave(close: boolean): PreparedSave | null {
  if (!gameDocument.serverGame.value) return null
  if (!gameSettingsDirty.value) {
    return { build: () => null, onSaved: (_game, fresh) => { if (fresh && close) gameSettingsOpen.value = false } }
  }
  const snapshot = currentSettingsSnapshot()
  const numbers = validateGeneralNumbers(snapshot.initialBalance, snapshot.delay)
  if (!numbers.valid) { validationError.value = numbers.issues[0]!.message; return null }
  const balance = validateDynamicBalance(snapshot.dynamicBalance)
  if (!balance.valid) { validationError.value = balance.issues[0]!.message; return null }
  return {
    build: base => mergeSavePayload(base, {
      initialBalance: snapshot.initialBalance,
      transition: { enabled: snapshot.enabled, delay: snapshot.delay },
      dynamicBalance: JSON.parse(JSON.stringify(snapshot.dynamicBalance)) as DynamicBalance,
    }),
    onSaved: (_game, fresh) => {
      if (!fresh) return
      if (settingsMatch(snapshot)) {
        validationError.value = ''
        if (close) gameSettingsOpen.value = false
      }
    },
  }
}

async function saveGameSettings(close = true): Promise<boolean> {
  if (!gameDocument.serverGame.value) return false
  return await autosave.saveNow('settings', () => prepareSettingsSave(close))
}

async function closeGameSettings() {
  if (!gameSettingsOpen.value) return
  if (gameSettingsDirty.value) {
    const ok = await saveGameSettings(false)
    if (!ok || gameSettingsDirty.value) return
  }
  gameSettingsOpen.value = false
}

function resetGameSettings() {
  autosave.cancelScheduled('settings')
  loadSettingsFromServer()
}

const renaming = ref(false)
const title = ref('')
const titleDirty = computed(() => renaming.value && !!gameDocument.serverGame.value && title.value.trim() !== gameDocument.serverGame.value.title)

function prepareTitleSave(closeRename: boolean): PreparedSave | null {
  const base = gameDocument.serverGame.value
  if (!base) return null
  const trimmed = title.value.trim()
  if (!trimmed) {
    if (closeRename) { validationError.value = 'Введите название игры.'; return null }
    return { build: () => null }
  }
  if (trimmed === base.title) {
    return { build: () => null, onSaved: (_game, fresh) => { if (fresh && closeRename) renaming.value = false } }
  }
  const target = trimmed
  return {
    build: baseDoc => baseDoc.title === target ? null : mergeSavePayload(baseDoc, { title: target }),
    onSaved: (saved, fresh) => {
      if (!fresh) return
      if (closeRename) renaming.value = false
      if (title.value.trim() === target) title.value = saved.title
      validationError.value = ''
    },
  }
}

async function renameGame() {
  if (!gameDocument.serverGame.value || !title.value.trim()) return
  if (title.value.trim() === gameDocument.serverGame.value.title) { renaming.value = false; return }
  await autosave.saveNow('title', () => prepareTitleSave(true))
}
async function toggleRename() {
  if (!gameDocument.serverGame.value) return
  if (renaming.value) { await renameGame(); return }
  title.value = gameDocument.serverGame.value.title
  renaming.value = true
}
function scheduleRename() {
  if (!gameDocument.serverGame.value) return
  autosave.schedule('title', 700, () => prepareTitleSave(false))
}
function cancelRename() {
  autosave.cancelScheduled('title')
  renaming.value = false
  if (gameDocument.serverGame.value) title.value = gameDocument.serverGame.value.title
}

const basePending = computed(() => gameDocument.loading.value || gameDocument.saving.value || autosave.saving.value || lobbyPending.value)
const guard = useGameNavigationGuard({
  isDirty: () => stageDirty.value || gameSettingsDirty.value || titleDirty.value || autosave.hasDirty.value,
  isBusy: () => basePending.value || legacyTransfer.transferPending.value,
  flush: () => flushAll(true),
})

const legacyTransfer = useGameLegacyTransfer({
  localGame,
  storageKey,
  isBusy: () => basePending.value || legacyTransfer.transferPending.value,
  captureContext: gameDocument.captureContext,
  isCurrent: gameDocument.isCurrent,
  removeTransferred,
  setConfirmed: gameDocument.setConfirmed,
  navigateToGame: async id => { await navigateTo(`/games/${id}`, { replace: true }) },
  runWithoutGuard: guard.runWithoutGuard,
})
const { transfer, transferPending, transferError } = legacyTransfer
const pending = computed(() => basePending.value || transferPending.value)
const error = computed(() => gameDocument.loadError.value || gameDocument.saveError.value || transferError.value || lobbyError.value || validationError.value)

const stageOrder = useGameStageOrder({
  getStages: () => stages.value,
  canDrag: () => !(pending.value || localMode.value || stageDirty.value),
  onReorder: (id, targetId) => { void reorderStage(id, targetId) },
})
const { dragging, dropTarget, startDrag, dragOver, endDrag, drop, moveStage } = stageOrder

function prepareStageSave(close: boolean): PreparedSave | null {
  const form = stageForm.value
  if (!form || !stageDirty.value) {
    return { build: () => null, onSaved: (_game, fresh) => { if (fresh && close) closeEditorStage() } }
  }
  const snapshot = normalizeStageForSave(form)
  const issues = validateStageSettings(snapshot)
  if (issues.length) { validationError.value = issues[0]!.message; return null }
  const revisionAtPrepare = editRevision.value
  return {
    build: base => {
      if (!base.stages.some(stage => stage.id === snapshot.id)) return null
      return mergeSavePayload(base, { stages: base.stages.map(stage => stage.id === snapshot.id ? snapshot : stage) })
    },
    onSaved: (savedGame, fresh) => {
      if (!fresh || revisionAtPrepare !== editRevision.value) return
      const saved = savedGame.stages.find(stage => stage.id === snapshot.id)
      if (!saved) return
      validationError.value = ''
      if (close) closeEditorStage()
      else setStageForm(saved)
    },
  }
}

async function saveStageSettings(close = true): Promise<boolean> {
  if (!gameDocument.serverGame.value || !stageForm.value) return false
  return await autosave.saveNow('stage', () => prepareStageSave(close))
}

function resetStageForm(stage: GameStage) {
  autosave.cancelScheduled('stage')
  resetEditorStageForm(stage)
  validationError.value = ''
}

async function closeStageSettings() {
  if (!stageForm.value) return
  if (stageDirty.value) {
    const ok = await saveStageSettings(false)
    if (!ok || stageDirty.value) return
  }
  closeEditorStage()
}

async function removeStage(id: string) {
  if (!gameDocument.serverGame.value || pending.value) return
  // Удаляемый этап можно не сохранять: его несохранённые правки отбрасываются вместе с ним.
  if (stageDirty.value && stageForm.value?.id !== id) {
    if (!await saveStageSettings(false) || stageDirty.value) return
  }
  if (stageForm.value?.id === id) autosave.cancelScheduled('stage')
  const ok = await autosave.saveNow('stages', () => ({
    build: base => mergeSavePayload(base, { stages: base.stages.filter(stage => stage.id !== id) }),
    onSaved: (saved, fresh) => {
      if (fresh && !saved.stages.some(stage => stage.id === id)) clearForRemovedStage(id)
    },
  }))
  if (ok) clearForRemovedStage(id)
}

async function changeCollection(stageId: string, deckId: string) {
  if (!gameDocument.serverGame.value || !deckId) return
  const revisionAtPrepare = editRevision.value
  await autosave.saveNow('stages', () => ({
    build: base => mergeSavePayload(base, {
      stages: base.stages.map(stage => stage.id === stageId ? { ...stage, deckId } : stage),
    }),
    onSaved: (saved, fresh) => {
      if (!fresh || editingStage.value !== stageId) return
      const updated = saved.stages.find(stage => stage.id === stageId)
      if (updated && revisionAtPrepare === editRevision.value) setStageForm(updated)
    },
  }))
}

async function reorderStage(id: string, targetId: string) {
  if (!gameDocument.serverGame.value || id === targetId) return
  await autosave.saveNow('stages', () => ({
    build: base => {
      const from = base.stages.findIndex(stage => stage.id === id)
      const to = base.stages.findIndex(stage => stage.id === targetId)
      if (from < 0 || to < 0) return null
      return mergeSavePayload(base, { stages: moveItem(base.stages, from, to) })
    },
  }))
}

async function addNewStage(stage: GameStage, openEditor: boolean, fromCollection = false): Promise<boolean> {
  if (!gameDocument.serverGame.value) return false
  return await autosave.saveNow('stages', () => ({
    build: base => mergeSavePayload(base, { stages: [...base.stages, stage] }),
    onSaved: (saved, fresh) => {
      if (!fresh) return
      const savedStage = saved.stages.find(item => item.id === stage.id)
      if (!savedStage) return
      if (fromCollection) adding.value = false
      if (openEditor) setStageForm(savedStage)
    },
  }))
}

async function addCollection(deckId: string) {
  const deck = availableCollections.value.find(item => item.id === deckId)
  if (!game.value || !deck || pending.value || categoryLoading.value || loadingCollections.value || collectionsError.value) return
  const stage = deck.type === 'JEOPARDY' ? createJeopardyStage(deck) : createQuizStage(deck)
  await addNewStage(stage, false, true)
}
async function addMarket() {
  if (!gameDocument.serverGame.value || pending.value || stageDirty.value) return
  await addNewStage(createMarketStage(), true)
}
async function addRoulette() {
  if (!gameDocument.serverGame.value || pending.value || stageDirty.value) return
  await addNewStage(createRouletteStage(), true)
}
async function addCase() {
  if (!gameDocument.serverGame.value || pending.value || stageDirty.value) return
  await addNewStage(createCaseStage(), true)
}
async function addAuction() {
  if (!gameDocument.serverGame.value || pending.value || stageDirty.value) return
  await addNewStage(createAuctionStage(), true)
}

async function flushTitleIfNeeded(forExit: boolean): Promise<boolean> {
  if (!renaming.value || !gameDocument.serverGame.value) return true
  if (title.value.trim() === gameDocument.serverGame.value.title) return true
  if (!title.value.trim()) {
    validationError.value = forExit ? 'Введите название игры перед выходом.' : 'Введите название игры.'
    return false
  }
  return await autosave.saveNow('title', () => prepareTitleSave(true))
}

async function flushAll(forExit = false): Promise<boolean> {
  validationError.value = ''
  if (!await flushTitleIfNeeded(forExit)) return false
  if (stageDirty.value) autosave.schedule('stage', 900, () => prepareStageSave(false))
  if (gameSettingsDirty.value) autosave.schedule('settings', 900, () => prepareSettingsSave(false))
  const ok = await autosave.flush()
  if (!ok) return false
  if (stageDirty.value || gameSettingsDirty.value || titleDirty.value) {
    if (!validationError.value) validationError.value = 'Проверьте и сохраните настройки игры и этапа.'
    return false
  }
  return true
}

async function openLobby() {
  if (!gameDocument.serverGame.value || pending.value) return
  lobbyError.value = ''
  if (!await flushAll()) return
  const context = gameDocument.captureContext()
  lobbyPending.value = true
  try {
    const session = await openLobbyWithConfirmation(gameDocument.serverGame.value.id)
    if (session && gameDocument.isCurrent(context)) {
      await guard.runWithoutGuard(async () => { await navigateTo(`/sessions/${session.id}`) })
    }
  } catch (failure) {
    if (gameDocument.isCurrent(context)) lobbyError.value = `Не удалось открыть лобби. ${gameError(failure)} Повторное открытие того же мероприятия возвращает уже созданное лобби с прежней опубликованной версией.`
  } finally {
    lobbyPending.value = false
  }
}

function discardAndReload() {
  autosave.reset()
  renaming.value = false
  title.value = ''
  closeEditorStage()
  stageToRemove.value = undefined
  gameSettingsOpen.value = false
  validationError.value = ''
  lobbyError.value = ''
  void gameDocument.loadGame()
}

async function recoverLegacyNavigation() {
  await guard.runWithoutGuard(async () => {
    await navigateTo({ path: route.path, query: { local: '1' } }, { replace: true })
  })
}

watch(stageForm, () => {
  if (!stageForm.value) { autosave.cancelScheduled('stage'); return }
  if (!stageDirty.value) { autosave.cancelScheduled('stage'); return }
  if (validationError.value) validationError.value = ''
  autosave.schedule('stage', 900, () => prepareStageSave(false))
}, { deep: true })

function scheduleSettingsSave() {
  if (!gameDocument.serverGame.value || localMode.value) return
  if (!gameSettingsDirty.value) { autosave.cancelScheduled('settings'); return }
  if (validationError.value) validationError.value = ''
  autosave.schedule('settings', 900, () => prepareSettingsSave(false))
}
watch(initialBalance, scheduleSettingsSave)
watch([transitionEnabled, transitionDelay], scheduleSettingsSave)
watch(dynamicBalance, scheduleSettingsSave, { deep: true })

onMounted(() => {
  watch([() => route.params.id, storageKey], () => {
    autosave.reset()
    renaming.value = false
    title.value = ''
    adding.value = false
    resetStageState()
    gameSettingsOpen.value = false
    initialBalance.value = 0
    lobbyPending.value = false
    validationError.value = ''
    lobbyError.value = ''
    endDrag()
  }, { flush: 'sync' })
  watch([() => route.fullPath, storageKey, legacyLoaded], () => { void gameDocument.loadGame() }, { immediate: true, flush: 'sync' })
})

const saveStatus = computed(() => {
  if (localMode.value) return { text: 'Локальный черновик — доступен только в этом браузере', tone: 'warning' as const }
  if (pending.value) return { text: 'Сохраняем изменения…', tone: 'info' as const }
  if (stageDirty.value || gameSettingsDirty.value || titleDirty.value || autosave.state.value === 'dirty') return { text: 'Есть несохранённые изменения', tone: 'warning' as const }
  if (gameDocument.saveError.value || autosave.state.value === 'error' || autosave.state.value === 'conflict') return { text: 'Ошибка сохранения', tone: 'error' as const }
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
                :error="validationError"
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
