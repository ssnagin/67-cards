/**
 * Перенос legacy-черновика игры из localStorage браузера на сервер: проверка формата,
 * отправка с revision 0, подтверждение «эхо»-сверкой ответа и удаление локальной копии.
 * Правила допустимости черновика (формат, типы этапов, лишние поля) — в utils/game-editor/legacyGame.
 */
import { computed, ref, type ComputedRef } from 'vue'
import { useApi } from '~/composables/api/useApi'
import { gameError } from '~/composables/content/useGameDrafts'
import { apiEndpoints } from '~/utils/apiEndpoints'
import type { GameDraft, LegacyGame } from '~/types/content/game'
import {
  LEGACY_EXTRA_FIELDS,
  LEGACY_INVALID_FORMAT,
  LEGACY_UNSUPPORTED_STAGE,
  legacyTransferBlock,
  legacyTransferPayload,
} from '~/utils/game-editor/legacyGame'

/**
 * Composable переноса локального черновика на сервер.
 * Возвращает флаги ожидания/ошибки и функцию transfer().
 */
export function useGameLegacyTransfer(options: {
  localGame: ComputedRef<LegacyGame | undefined>
  storageKey: ComputedRef<string | null>
  isBusy: () => boolean
  captureContext: () => { generation: number; key: string | null; id: string }
  isCurrent: (context: { generation: number; key: string | null; id: string }) => boolean
  removeTransferred: (snapshot: LegacyGame, key: string) => boolean
  setConfirmed: (game: GameDraft) => void
  navigateToGame: (id: string) => Promise<void>
  runWithoutGuard: <T>(action: () => Promise<T>) => Promise<T>
}) {
  const api = useApi()
  const transferPending = ref(false)
  const transferError = ref('')
  const hasLocalGame = computed(() => !!options.localGame.value)

  /**
   * Переносит локальный черновик на сервер и переводит экран на серверную версию игры.
   * При блокировке (формат/этап/лишние поля) или рассогласовании данных локальная
   * копия сохраняется, а ошибка показывается пользователю.
   */
  async function transfer() {
    const source = options.localGame.value
    const key = options.storageKey.value
    if (!source || !key || options.isBusy()) return
    // Проверка допустимости: переносим только черновики, которые сервер примет без потерь.
    const blocker = legacyTransferBlock(source)
    if (blocker) {
      transferError.value = blocker === 'format' ? LEGACY_INVALID_FORMAT : blocker === 'stage' ? LEGACY_UNSUPPORTED_STAGE : LEGACY_EXTRA_FIELDS
      return
    }
    const { snapshot, stages } = legacyTransferPayload(source)
    // Контекст ловит смену пользователя/игры во время запроса: чужой результат не применяем.
    const context = options.captureContext()
    transferPending.value = true
    transferError.value = ''
    try {
      // revision: 0 — создаём игру на сервере как новую; id берётся из черновика,
      // чтобы серверная и локальная версии остались узнаваемо одной игрой.
      const result = await api.request(apiEndpoints.events.save(snapshot.id), {
        body: { title: snapshot.title, revision: 0, stages },
      })
      if (!options.isCurrent(context)) return
      // Эхо-сверка: серверный ответ должен побайтово совпадать с отправленным.
      // Расхождение означает, что сервер изменил данные — перенос не подтверждён,
      // и локальную копию удалять нельзя.
      const returned = result.stages.map(stage => ({ id: stage.id, type: stage.type, title: stage.title, deckId: stage.deckId ?? null }))
      if (result.id !== snapshot.id || result.title !== snapshot.title || JSON.stringify(returned) !== JSON.stringify(stages)) {
        throw new Error('mismatch')
      }
      // removeTransferred вернёт false, если локальный черновик изменился, пока висел
      // запрос: тогда тоже не удаляем — пользователь мог дописать что-то в браузере.
      if (!options.removeTransferred(snapshot, key)) throw new Error('local changed')
      // Документ уже подтверждён сервером, поэтому переходим в обход guard:
      // flush при уходе не нужен, всё было сохранено этим переносом.
      options.setConfirmed(result)
      await options.runWithoutGuard(async () => {
        await options.navigateToGame(result.id)
      })
    } catch (failure) {
      if (!options.isCurrent(context)) return
      transferError.value = failure instanceof Error && ['mismatch', 'local changed'].includes(failure.message)
        ? 'Перенос не подтверждён: локальные или серверные данные отличаются. Локальная запись сохранена.'
        : `Перенос не выполнен. ${gameError(failure)}`
    } finally {
      transferPending.value = false
    }
  }

  return { transferPending, transferError, hasLocalGame, transfer }
}
