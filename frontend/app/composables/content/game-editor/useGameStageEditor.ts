/**
 * Состояние формы настроек этапа: клонированная копия этапа для правок, проверка
 * «грязности» против подтверждённой серверной версии и счётчик ревизий правок.
 * Клон нужен, чтобы редактор не мутировал документ игры до сохранения.
 */
import { computed, ref, watch } from 'vue'
import type { GameStage } from '~/types/content/game'
import { cloneStage, deepEqualJson } from '~/utils/game-editor/stageNormalization'

/**
 * Composable формы настроек этапа.
 * Возвращает форму, признак грязности, счётчик ревизий и действия открытия/закрытия/сброса.
 */
export function useGameStageEditor(options: {
  getStages: () => GameStage[]
  onError: (message: string) => void
  onOpenJeopardy?: () => void
}) {
  const stageForm = ref<GameStage>()
  const stageToRemove = ref<GameStage>()
  // Ревизия правок формы: инкремент на каждое изменение. Редактор запоминает её значение
  // в момент prepare сохранения и в onSaved проверяет, не менялась ли форма — если да,
  // состояние формы (закрытие/обновление) не трогает, чтобы не затереть свежий ввод.
  const editRevision = ref(0)

  const editingStage = computed(() => stageForm.value?.id)
  // Подтверждённая версия этапа из актуального документа игры — база для сравнения.
  const confirmedStage = computed(() => {
    if (!stageForm.value) return undefined
    return options.getStages().find(stage => stage.id === stageForm.value?.id)
  })
  // Грязность: глубокое JSON-сравнение формы с подтверждённой версией; форма хранит клон,
  // поэтому сравнение по ссылке ничего не сказало бы.
  const stageDirty = computed(() => !!stageForm.value && !!confirmedStage.value && !deepEqualJson(confirmedStage.value, stageForm.value))

  // flush: 'sync' — ревизия обязана расти синхронно с правкой: счётчики в редакторе
  // считывают editRevision сразу после изменения формы, не дожидаясь flush watch'ов.
  watch(stageForm, () => { editRevision.value++ }, { deep: true, flush: 'sync' })

  /** Ставит в форму клон этапа (или очищает её): клон изолирует правки от документа игры. */
  function setForm(stage?: GameStage) {
    stageForm.value = stage ? cloneStage(stage) : undefined
  }

  /**
   * Открывает этап в форме (повторный клик по тому же этапу закрывает форму).
   * При несохранённых правках отказывает: редактор допускает только одну форму за раз.
   */
  function editStage(stage: GameStage) {
    if (stageDirty.value) { options.onError('Сначала сохраните настройки этапа.'); return }
    if (editingStage.value === stage.id) { closeStageSettings(); return }
    // Jeopardy-категории подтягиваются из коллекций — открываем загрузку заранее.
    if (stage.type === 'JEOPARDY') options.onOpenJeopardy?.()
    setForm(stage)
  }

  /** Возвращает форму к состоянию этапа (или закрывает её без аргумента). */
  function resetStageForm(stage?: GameStage) {
    setForm(stage)
  }

  /** Закрывает форму настроек этапа. */
  function closeStageSettings() {
    setForm(undefined)
  }

  /** Запрашивает подтверждение удаления этапа (диалог показывает UI по stageToRemove). */
  function requestRemoveStage(stage: GameStage) {
    stageToRemove.value = stage
  }

  /** Отменяет запрос удаления этапа. */
  function cancelRemoveStage() {
    stageToRemove.value = undefined
  }

  /** Стирает форму и подтверждение удаления, если они относятся к удалённому этапу. */
  function clearForRemovedStage(id: string) {
    if (stageForm.value?.id === id) setForm(undefined)
    if (stageToRemove.value?.id === id) stageToRemove.value = undefined
  }

  /** Полностью сбрасывает состояние формы (при смене игры в роуте). */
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
