import { computed, ref, watch } from 'vue'
import type { GameStage } from '~/types/content/game'
import { cloneStage, deepEqualJson } from '~/utils/game-editor/stageNormalization'

export function useGameStageEditor(options: {
  getStages: () => GameStage[]
  onError: (message: string) => void
  onOpenJeopardy?: () => void
}) {
  const stageForm = ref<GameStage>()
  const stageToRemove = ref<GameStage>()
  const editRevision = ref(0)

  const editingStage = computed(() => stageForm.value?.id)
  const confirmedStage = computed(() => {
    if (!stageForm.value) return undefined
    return options.getStages().find(stage => stage.id === stageForm.value?.id)
  })
  const stageDirty = computed(() => !!stageForm.value && !!confirmedStage.value && !deepEqualJson(confirmedStage.value, stageForm.value))

  watch(stageForm, () => { editRevision.value++ }, { deep: true, flush: 'sync' })

  function setForm(stage?: GameStage) {
    stageForm.value = stage ? cloneStage(stage) : undefined
  }

  function editStage(stage: GameStage) {
    if (stageDirty.value) { options.onError('Сначала сохраните настройки этапа.'); return }
    if (editingStage.value === stage.id) { closeStageSettings(); return }
    if (stage.type === 'JEOPARDY') options.onOpenJeopardy?.()
    setForm(stage)
  }

  function resetStageForm(stage?: GameStage) {
    setForm(stage)
  }

  function closeStageSettings() {
    setForm(undefined)
  }

  function requestRemoveStage(stage: GameStage) {
    stageToRemove.value = stage
  }

  function cancelRemoveStage() {
    stageToRemove.value = undefined
  }

  function clearForRemovedStage(id: string) {
    if (stageForm.value?.id === id) setForm(undefined)
    if (stageToRemove.value?.id === id) stageToRemove.value = undefined
  }

  function resetState() {
    stageForm.value = undefined
    stageToRemove.value = undefined
    editRevision.value = 0
  }

  return {
    stageForm,
    stageToRemove,
    editRevision,
    editingStage,
    stageDirty,
    editStage,
    resetStageForm,
    closeStageSettings,
    requestRemoveStage,
    cancelRemoveStage,
    clearForRemovedStage,
    setForm,
    resetState,
  }
}
