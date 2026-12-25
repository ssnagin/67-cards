import useAppAuth from '~/composables/auth/useAppAuth'
import { useApi } from '~/composables/api/useApi'
import type { GameDraft, LegacyGame } from '~/types/content/game'
import { apiEndpoints } from '~/utils/apiEndpoints'

/**
 * Преобразует ошибку API в понятное сообщение для экрана черновиков.
 * Отдельно обрабатывает конфликт 409 (черновик изменён/уже существует).
 */
export function gameError(failure: unknown) {
  const e = failure as { statusCode?: number; data?: { message?: string } }
  if (e.statusCode === 409) return e.data?.message || 'Черновик изменён или уже существует на сервере. Обновите страницу и проверьте данные перед повтором.'
  return e.data?.message || 'Не удалось выполнить запрос. Проверьте соединение и повторите.'
}

/**
 * Состояние списка черновиков игр пользователя: серверные черновики,
 * локальные legacy-черновики из localStorage и операции обновления/создания.
 *
 * @param options `list: false` — не загружать список автоматически при монтировании
 */
export function useGameDrafts(options: { list?: boolean } = {}) {
  const { user } = useAppAuth()
  const api = useApi()
  const drafts = ref<GameDraft[]>([])
  const legacy = ref<LegacyGame[]>([])
  const error = ref('')
  const legacyRaw = ref('')
  const legacyLoaded = ref(false)
  let requestGeneration = 0
  const pending = ref(false)
  let createId: string | undefined
  const storageKey = computed(() => user.value ? `67cards:game-drafts:${user.value.id}` : null)

  /** Читает локальные legacy-черновики текущего пользователя и валидирует их формат. */
  function loadLegacy() {
    legacy.value = []
    legacyRaw.value = ''
    legacyLoaded.value = false
    if (!storageKey.value) return
    try {
      const raw = localStorage.getItem(storageKey.value) ?? '[]'
      legacyRaw.value = raw
      const parsed: unknown = JSON.parse(raw)
      if (!Array.isArray(parsed)) throw new Error('Invalid data')
      legacy.value = parsed.filter((item): item is LegacyGame => item !== null && typeof item === 'object' && typeof item.id === 'string')
      if (legacy.value.length === parsed.length) legacyRaw.value = ''
    } catch { error.value = 'Не удалось прочитать локальные черновики. Данные в браузере сохранены.' }
    finally { legacyLoaded.value = true }
  }

  /**
   * Перезагружает серверные черновики и локальные legacy-записи.
   * Запросы, устаревшие из-за смены пользователя или поколения, игнорируются.
   */
  async function refresh() {
    if (!storageKey.value) return
    const key = storageKey.value
    const generation = ++requestGeneration
    pending.value = true
    error.value = ''
    loadLegacy()
    try {
      const result = await api.request(apiEndpoints.events.list)
      if (key === storageKey.value && generation === requestGeneration) drafts.value = result
    } catch (failure) { if (key === storageKey.value && generation === requestGeneration) error.value = gameError(failure) }
    finally { if (generation === requestGeneration) pending.value = false }
  }

  /**
   * Создаёт новый черновик «Новая игра» с идемпотентным id,
   * повторяемым при ошибке до успешного ответа сервера.
   */
  async function create() {
    if (pending.value) return
    pending.value = true
    error.value = ''
    const id = createId ??= crypto.randomUUID()
    const key = storageKey.value
    const generation = ++requestGeneration
    try {
      const result = await api.request(apiEndpoints.events.save(id), { body: { title: 'Новая игра', revision: 0, stages: [] } })
      if (key !== storageKey.value || generation !== requestGeneration) return
      createId = undefined
      drafts.value = [result, ...drafts.value]
      return result
    } catch (failure) { if (generation === requestGeneration) error.value = gameError(failure) }
    finally { if (generation === requestGeneration) pending.value = false }
  }
  // Удаляем только неизменившуюся запись того же пользователя после подтверждения сервера.
  /** Удаляет локальный legacy-черновик, только если он не изменился с момента снимка. */
  function removeTransferred(snapshot: LegacyGame, key: string) {
    if (storageKey.value !== key) return false
    try {
      const current: unknown = JSON.parse(localStorage.getItem(key) ?? '[]')
      if (!Array.isArray(current)) return false
      const matches = current.filter(item => item?.id === snapshot.id)
      if (matches.length !== 1 || JSON.stringify(matches[0]) !== JSON.stringify(snapshot)) return false
      localStorage.setItem(key, JSON.stringify(current.filter(item => item?.id !== snapshot.id)))
      loadLegacy()
      return true
    } catch { return false }
  }
  onMounted(() => {
    const reload = () => {
      requestGeneration++
      pending.value = false
      drafts.value = []
      createId = undefined
      error.value = ''
      loadLegacy()
      if (options.list !== false) void refresh()
    }
    reload()
    watch(storageKey, reload, { flush: 'sync' })
  })
  return { drafts, legacy, legacyRaw, legacyLoaded, error, pending, create, refresh, removeTransferred, storageKey }
}
