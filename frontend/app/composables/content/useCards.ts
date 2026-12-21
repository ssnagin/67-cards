import { useApi } from '~/composables/api/useApi'
import { apiEndpoints } from '~/utils/apiEndpoints'
import type { Card } from '~/types/content/card'

/**
 * CRUD-состояние карточек одной колоды: список, загрузка и операции изменения.
 * Возвращает реактивные `cards`, `pending`, `error` и методы API.
 *
 * @param deckId идентификатор колоды, с которой работает composable
 */
export function useCards(deckId: string) {
  const api = useApi()
  const cards = ref<Card[]>([])
  const pending = ref(false)
  const error = ref('')

  /** Загружает список карточек колоды и обновляет реактивное состояние. */
  async function list() {
    error.value = ''
    pending.value = true
    try {
      cards.value = await api.request(apiEndpoints.cards(deckId).list)
    } catch (cause) {
      error.value = 'Не удалось загрузить карточки.'
      throw cause
    } finally {
      pending.value = false
    }
  }

  /** Создаёт карточку через API и возвращает сохранённую версию. */
  async function create(card: Card) {
    error.value = ''
    try {
      return await api.request(apiEndpoints.cards(deckId).create, { body: card })
    } catch (cause) {
      error.value = 'Не удалось создать карточку.'
      throw cause
    }
  }

  /** Обновляет существующую карточку целиком. */
  async function update(cardId: string, card: Card) {
    error.value = ''
    try {
      return await api.request(apiEndpoints.cards(deckId).update(cardId), { body: card })
    } catch (cause) {
      error.value = 'Не удалось обновить карточку.'
      throw cause
    }
  }

  /** Удаляет карточку по её идентификатору. */
  async function remove(cardId: string) {
    error.value = ''
    try {
      await api.request(apiEndpoints.cards(deckId).delete(cardId))
    } catch (cause) {
      error.value = 'Не удалось удалить карточку.'
      throw cause
    }
  }

  return { cards, pending, error, list, create, update, remove }
}
