import { computed, ref, type Ref } from 'vue'
import type { useGameDocument } from '~/composables/content/game-editor/useGameDocument'
import type { PreparedSave, useGameAutosave } from '~/composables/content/game-editor/useGameAutosave'
import type { DynamicBalance } from '~/types/content/game'
import { validateDynamicBalance, validateGeneralNumbers } from '~/utils/game-editor/gameValidation'
import { defaultDynamicBalance } from '~/utils/game-editor/stageFactories'
import { deepEqualJson, mergeSavePayload } from '~/utils/game-editor/stageNormalization'

export function useGameSettings({ serverGame, autosave, stageDirty, validationError }: {
  serverGame: ReturnType<typeof useGameDocument>['serverGame']
  autosave: Pick<ReturnType<typeof useGameAutosave>, 'saveNow' | 'schedule' | 'cancelScheduled'>
  stageDirty: Readonly<Ref<boolean>>
  validationError: Ref<string>
}) {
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
    const current = serverGame.value
    if (!current) return false
    return initialBalance.value !== current.initialBalance
      || transitionEnabled.value !== (current.transition?.enabled ?? false)
      || transitionDelay.value !== (current.transition?.delay ?? 10)
      || !deepEqualJson(dynamicBalance.value, current.dynamicBalance ?? defaultDynamicBalance())
  })

  function loadSettingsFromServer() {
    const current = serverGame.value
    if (!current) return
    initialBalance.value = current.initialBalance
    transitionEnabled.value = current.transition?.enabled ?? false
    transitionDelay.value = current.transition?.delay ?? 10
    dynamicBalance.value = JSON.parse(JSON.stringify(current.dynamicBalance ?? defaultDynamicBalance())) as DynamicBalance
  }

  function showGameSettings() {
    if (!serverGame.value) return
    if (gameSettingsDirty.value) { validationError.value = 'Сначала сохраните общие настройки.'; return }
    if (stageDirty.value) { validationError.value = 'Сначала сохраните настройки этапа.'; return }
    loadSettingsFromServer()
    gameSettingsOpen.value = !gameSettingsOpen.value
  }

  function prepareSettingsSave(close: boolean): PreparedSave | null {
    if (!serverGame.value) return null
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
    if (!serverGame.value) return false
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

  function scheduleSettingsSave() {
    if (!serverGame.value) return
    if (!gameSettingsDirty.value) { autosave.cancelScheduled('settings'); return }
    if (validationError.value) validationError.value = ''
    autosave.schedule('settings', 900, () => prepareSettingsSave(false))
  }

  return {
    gameSettingsOpen,
    initialBalance,
    transitionEnabled,
    transitionDelay,
    dynamicBalance,
    gameSettingsDirty,
    prepareSettingsSave,
    showGameSettings,
    saveGameSettings,
    closeGameSettings,
    resetGameSettings,
    scheduleSettingsSave,
  }
}
