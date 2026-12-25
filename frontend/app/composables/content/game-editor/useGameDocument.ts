/**
 * Серверный документ игры: загрузка с сервера и запись с оптимистичной блокировкой
 * по ревизии (revision). Счётчик поколений (requestGeneration) защищает от устаревших
 * ответов: при смене игры/пользователя поздние результаты отбрасываются.
 */
import { ref } from 'vue'
import { useApi } from '~/composables/api/useApi'
import { gameError } from '~/composables/content/useGameDrafts'
import { apiEndpoints } from '~/utils/apiEndpoints'
import type { GameDraft } from '~/types/content/game'

import type { GameSavePayload } from '~/utils/game-editor/stageNormalization'

export type { GameSavePayload } from '~/utils/game-editor/stageNormalization'
export { mergeSavePayload } from '~/utils/game-editor/stageNormalization'

/** Исход записи: успех с актуальным документом либо ошибка; stale — документ сменился,
 *  conflict — серверная ревизия устарела (409). */
export type SaveOutcome =
  | { ok: true; game: GameDraft }
  | { ok: false; stale?: boolean; conflict?: boolean; error?: string }

/**
 * Composable загрузки и записи игрового документа.
 * Возвращает состояние (serverGame, флаги загрузки/сохранения/ошибок) и действия
 * loadGame/write, а также captureContext/isCurrent для защиты от устаревших ответов.
 */
export function useGameDocument(options: {
  gameId: () => string
  localMode: () => boolean
  storageKey: ComputedRef<string | null>
  legacyLoaded: Ref<boolean>
  hasLegacyDraft: (id: string) => boolean
  onRecoverLegacy: () => Promise<void>
}) {
  const api = useApi()
  const serverGame = ref<GameDraft>()
  const loading = ref(false)
  const saving = ref(false)
  const ready = ref(false)
  const loadError = ref('')
  const saveError = ref('')
  const conflict = ref(false)
  // Поколение запросов: инкремент при каждой загрузке. Любое асинхронное продолжение
  // сверяется с текущим поколением — так ответ старой загрузки не перезапишет новый документ.
  let requestGeneration = 0

  /** Снимок контекста (поколение, ключ хранилища, id игры) для последующей проверки актуальности. */
  function captureContext() {
    return { generation: requestGeneration, key: options.storageKey.value, id: options.gameId() }
  }

  /** true, если контекст не устарел: ни игра, ни пользователь (storageKey) не менялись. */
  function isCurrent(context: ReturnType<typeof captureContext>) {
    return context.generation === requestGeneration
      && context.key === options.storageKey.value
      && context.id === options.gameId()
  }

  /** Загружает игру с сервера (или помечает готовым локальный черновик); устаревшие ответы отбрасываются. */
  async function loadGame() {
    const generation = ++requestGeneration
    const key = options.storageKey.value
    const id = options.gameId()
    serverGame.value = undefined
    loadError.value = ''
    saveError.value = ''
    conflict.value = false
    loading.value = false
    ready.value = false
    if (!key || !options.legacyLoaded.value) return
    // Локальный черновик с сервера не приходит — достаточно пометить документ готовым.
    if (options.localMode()) { ready.value = true; return }
    loading.value = true
    try {
      const result = await api.request(apiEndpoints.events.get(id))
      // Тройная stale-проверка (поколение, ключ, id): пока висел запрос, пользователь
      // мог сменить игру или аккаунт — чужой ответ не сохраняем.
      if (generation === requestGeneration && key === options.storageKey.value && id === options.gameId()) serverGame.value = result
    } catch (failure) {
      if (generation !== requestGeneration || key !== options.storageKey.value || id !== options.gameId()) return
      // 404 при живом локальном черновике означает, что серверная копия потеряна:
      // возвращаем пользователя в локальный режим, чтобы работа не пропала.
      if ((failure as { statusCode?: number }).statusCode === 404 && options.hasLegacyDraft(id)) {
        await options.onRecoverLegacy()
      } else loadError.value = gameError(failure)
    } finally {
      if (generation === requestGeneration && key === options.storageKey.value && id === options.gameId()) {
        loading.value = false
        ready.value = true
      }
    }
  }

  /**
   * Отправляет изменение на сервер с ревизией base.revision (оптимистичная блокировка:
   * если кто-то успел сохранить раньше, сервер вернёт 409 — conflict).
   * Возвращает SaveOutcome; результат устаревшего запроса помечается stale.
   */
  async function write(payload: GameSavePayload): Promise<SaveOutcome> {
    // В локальном режиме писать некуда — автосейв получает stale и не мучается.
    if (!serverGame.value || options.localMode()) return { ok: false, stale: true }
    const context = captureContext()
    const base = serverGame.value
    saving.value = true
    saveError.value = ''
    conflict.value = false
    try {
      const result = await api.request(apiEndpoints.events.save(base.id), {
        body: {
          title: payload.title,
          revision: base.revision,
          stages: payload.stages,
          initialBalance: payload.initialBalance,
          transition: payload.transition,
          dynamicBalance: payload.dynamicBalance,
        },
      })
      if (!isCurrent(context)) return { ok: false, stale: true }
      serverGame.value = result
      return { ok: true, game: result }
    } catch (failure) {
      if (!isCurrent(context)) return { ok: false, stale: true }
      const isConflict = (failure as { statusCode?: number }).statusCode === 409
      const error = gameError(failure)
      saveError.value = error
      if (isConflict) conflict.value = true
      return { ok: false, conflict: isConflict, error }
    } finally {
      if (isCurrent(context)) saving.value = false
    }
  }

  /** Помечает документ подтверждённым (используется после переноса legacy-черновика). */
  function setConfirmed(game: GameDraft) {
    serverGame.value = game
  }

  /** Стирает ошибку последнего сохранения (при успешной правке или повторной попытке). */
  function clearSaveError() {
    saveError.value = ''
  }

  return {
    serverGame,
    loading,
    saving,
    ready,
    loadError,
    saveError,
    conflict,
    loadGame,
    write,
    captureContext,
    isCurrent,
    setConfirmed,
    clearSaveError,
  }
}
