/**
 * Переименование игры: форма заголовка, признак грязности и сохранение через автосейв.
 * Сохранение идемпотентно: если заголовок уже совпал с серверным — запрос не уходит.
 */
import { computed, ref, type Ref } from 'vue'
import type { useGameDocument } from '~/composables/content/game-editor/useGameDocument'
import type { PreparedSave, useGameAutosave } from '~/composables/content/game-editor/useGameAutosave'
import { mergeSavePayload } from '~/utils/game-editor/stageNormalization'

/**
 * Composable переименования игры.
 * Возвращает состояние формы заголовка и действия сохранения/отмены/flush.
 */
export function useGameTitle({ serverGame, autosave, validationError }: {
  serverGame: ReturnType<typeof useGameDocument>['serverGame']
  autosave: Pick<ReturnType<typeof useGameAutosave>, 'saveNow' | 'schedule' | 'cancelScheduled'>
  validationError: Ref<string>
}) {
  const renaming = ref(false)
  const title = ref('')
  // Грязность учитывает только активный режим переименования: вне его правки не бывает.
  const titleDirty = computed(() => renaming.value && !!serverGame.value && title.value.trim() !== serverGame.value.title)

  /**
   * Готовит план сохранения заголовка: build() не отправляет запрос, если заголовок уже
   * совпадает с серверным или с целевым значением base (идемпотентность против повторных
   * сохранений). null — заголовок пуст и сохранение невозможно.
   */
  function prepareTitleSave(closeRename: boolean): PreparedSave | null {
    const base = serverGame.value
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
        // Синхронизируем поле с нормализованным значением сервера (trim и пр.),
        // но только если пользователь с момента prepare ничего не менял.
        if (title.value.trim() === target) title.value = saved.title
        validationError.value = ''
      },
    }
  }

  /** Сохраняет новый заголовок немедленно; пустой/совпадающий заголовок — просто выход из режима. */
  async function renameGame() {
    if (!serverGame.value || !title.value.trim()) return
    if (title.value.trim() === serverGame.value.title) { renaming.value = false; return }
    await autosave.saveNow('title', () => prepareTitleSave(true))
  }
  async function toggleRename() {
    if (!serverGame.value) return
    if (renaming.value) { await renameGame(); return }
    title.value = serverGame.value.title
    renaming.value = true
  }
  /** Дебаунс-автосохранение при вводе заголовка (700 мс). */
  function scheduleRename() {
    if (!serverGame.value) return
    autosave.schedule('title', 700, () => prepareTitleSave(false))
  }
  function cancelRename() {
    autosave.cancelScheduled('title')
    renaming.value = false
    if (serverGame.value) title.value = serverGame.value.title
  }

  async function flushTitleIfNeeded(forExit: boolean): Promise<boolean> {
    if (!renaming.value || !serverGame.value) return true
    if (title.value.trim() === serverGame.value.title) return true
    if (!title.value.trim()) {
      validationError.value = forExit ? 'Введите название игры перед выходом.' : 'Введите название игры.'
      return false
    }
    return await autosave.saveNow('title', () => prepareTitleSave(true))
  }

  return {
    renaming,
    title,
    titleDirty,
    renameGame,
    toggleRename,
    scheduleRename,
    cancelRename,
    flushTitleIfNeeded,
  }
}
