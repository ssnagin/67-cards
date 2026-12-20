import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useOpenLobby } from '~/composables/content/useOpenLobby'
import { gameError, useGameDrafts } from '~/composables/content/useGameDrafts'
import type { GameStage } from '~/types/content/game'
import { createAuctionStage, createCaseStage, createJeopardyStage, createMarketStage, createQuizStage, createRouletteStage } from '~/utils/game-editor/stageFactories'
import { moveItem } from '~/utils/game-editor/stageOrder'
import { validStages } from '~/utils/game-editor/legacyGame'
import { mergeSavePayload, normalizeStageForSave } from '~/utils/game-editor/stageNormalization'
import { validateStageSettings } from '~/utils/game-editor/validation/index'
import { useGameDocument } from '~/composables/content/game-editor/useGameDocument'
import { useGameAutosave, type PreparedSave } from '~/composables/content/game-editor/useGameAutosave'
import { useGameCollections } from '~/composables/content/game-editor/useGameCollections'
import { useJeopardyCategories } from '~/composables/content/game-editor/useJeopardyCategories'
import { useGameStageEditor } from '~/composables/content/game-editor/useGameStageEditor'
import { useGameStageOrder } from '~/composables/content/game-editor/useGameStageOrder'
import { useGameLegacyTransfer } from '~/composables/content/game-editor/useGameLegacyTransfer'
import { useGameNavigationGuard } from '~/composables/content/game-editor/useGameNavigationGuard'
import { useGameTitle } from '~/composables/content/game-editor/useGameTitle'
import { useGameSettings } from '~/composables/content/game-editor/useGameSettings'

export function useGameEditor() {

  const route = useRoute()
  const openLobbyWithConfirmation = useOpenLobby()
  const { legacy, legacyLoaded, error: listError, removeTransferred, storageKey } = useGameDrafts({ list: false })
  const localMode = computed(() => route.query.local === '1')
  const eventId = computed(() => String(route.params.id))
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

  const {
    gameSettingsOpen, initialBalance, transitionEnabled, transitionDelay, dynamicBalance, gameSettingsDirty,
    prepareSettingsSave, showGameSettings, saveGameSettings, closeGameSettings, resetGameSettings,
    scheduleSettingsSave: scheduleGeneralSettingsSave,
  } = useGameSettings({ serverGame: gameDocument.serverGame, autosave, stageDirty, validationError })

  const { renaming, title, titleDirty, renameGame, toggleRename, scheduleRename, cancelRename, flushTitleIfNeeded } =
    useGameTitle({ serverGame: gameDocument.serverGame, autosave, validationError })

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
    if (!localMode.value) scheduleGeneralSettingsSave()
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

  onBeforeUnmount(() => {
    autosave.dispose()
  })

  const saveStatus = computed(() => {
    if (localMode.value) return { text: 'Локальный черновик — доступен только в этом браузере', tone: 'warning' as const }
    if (pending.value) return { text: 'Сохраняем изменения…', tone: 'info' as const }
    if (stageDirty.value || gameSettingsDirty.value || titleDirty.value || autosave.state.value === 'dirty') return { text: 'Есть несохранённые изменения', tone: 'warning' as const }
    if (gameDocument.saveError.value || autosave.state.value === 'error' || autosave.state.value === 'conflict') return { text: 'Ошибка сохранения', tone: 'error' as const }
    return { text: 'Все изменения сохранены', tone: 'success' as const }
  })
  return {
    localMode, localGame, game, ready, stages, pending, error, listError, eventId, validationError, stageToRemove,
    collections, collectionsById, availableCollections, deckStatuses,
    loadingCollections, collectionsError, adding,
    categoryDeck, categoryPickerOpen, categorySearch, categoryCards, categoryCardErrors, categoryLoading,
    stageForm, editingStage, stageDirty, dragging, dropTarget,
    gameSettingsOpen, gameSettingsDirty, initialBalance, transitionEnabled, transitionDelay, dynamicBalance,
    renaming, title, saveStatus,
    loadCollections, toggleCollections, addCollection, addMarket, addAuction, addRoulette, addCase,
    changeCollection, saveStageSettings, resetStageForm, closeStageSettings, editStage,
    requestRemoveStage, cancelRemoveStage, removeStage,
    moveStage, startDrag, dragOver, endDrag, drop,
    moveCategory, removeCategory, addCategory, openCategoryPicker, chooseCategoryDeck,
    transfer, discardAndReload, scheduleRename, renameGame, cancelRename, toggleRename,
    showGameSettings, closeGameSettings, resetGameSettings, saveGameSettings, openLobby,
  }
}
