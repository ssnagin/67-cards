import { toRaw } from 'vue'
import type { Card } from '~/types/content/card'

// structuredClone не умеет клонировать Vue-реактивные прокси (props/ref отдают их
// наружу). toRaw снимает обёртку до исходного plain-объекта — после этого клонирование
// работает, а данные (чистый JSON с бэкенда) остаются нетронутыми.
function cloneCard(card: Card): Card {
  return structuredClone(toRaw(card))
}

// Per-card черновик с сериализованным автосохранением.
//
// Один владелец состояния на карточку: единый черновик (deep-копия), единый debounce-таймер,
// не больше одного PUT в полёте. Счётчик ревизий защищает от гонки: правки во время PUT
// не затираются ответом сервера, а досохранение продолжается до полного сброса dirty (trailing).
// flush() — настоящий барьер: если сохранение уже идёт, присоединяется к нему и резолвится
// только когда `!dirty`; возвращает false только при реальной ошибке.
export function useCardDraft(
  card: Card,
  persist: (card: Card) => Promise<Card>,
  options?: { debounceMs?: number },
) {
  const debounceMs = options?.debounceMs ?? 900
  const draft = ref<Card>(cloneCard(card))
  const dirty = ref(false)
  const error = ref('')
  const saving = ref(false)

  let timer: ReturnType<typeof setTimeout> | undefined
  let pendingSave: Promise<boolean> | null = null
  let revision = 0
  let disposed = false

  // Любое изменение: инкремент ревизии, пометка грязным, перепланирование debounce.
  function edit() {
    if (disposed) return
    revision++
    dirty.value = true
    error.value = ''
    clearTimeout(timer)
    timer = setTimeout(() => { void flush() }, debounceMs)
  }

  // Цикл: сохранять, пока dirty. Если во время PUT пришли правки — повторяем (trailing).
  async function doSave(): Promise<boolean> {
    while (dirty.value) {
      saving.value = true
      const revisionAtSend = revision
      const snapshot = cloneCard(draft.value)
      try {
        const saved = await persist(snapshot)
        error.value = ''
        if (revision === revisionAtSend) {
          // Правок за время полёта не было — принимаем ответ сервера как baseline.
          draft.value = saved
          dirty.value = false
        } else if (!draft.value.id && saved.id) {
          // Правки были; не затираем их, только подхватываем id, если карточка создавалась.
          draft.value = { ...draft.value, id: saved.id }
        }
      } catch {
        error.value = 'Не удалось сохранить карточку.'
        return false
      } finally {
        saving.value = false
      }
    }
    return true
  }

  // Барьер: сохранить сейчас, дождаться полного сохранения (включая trailing).
  async function flush(): Promise<boolean> {
    if (disposed) return false
    if (pendingSave) return pendingSave
    if (!dirty.value) return true
    pendingSave = doSave()
    try {
      return await pendingSave
    } finally {
      pendingSave = null
    }
  }

  function dispose() {
    disposed = true
    clearTimeout(timer)
  }

  const hasUnsaved = computed(() => dirty.value)

  return { draft, dirty, error, saving, edit, flush, dispose, hasUnsaved }
}
