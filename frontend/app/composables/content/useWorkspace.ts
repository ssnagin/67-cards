import { useApi } from '~/composables/api/useApi'
import { apiEndpoints } from '~/utils/apiEndpoints'
import type { Deck, CreateDeckPayload } from '~/types/content/deck'

const PAGE_SIZE = 10

/**
 * Состояние рабочей области ведущего: постраничный список колод,
 * создание колоды и защита от устаревших ответов при быстрых перезагрузках.
 */
export function useWorkspace() {
  const api = useApi()
  const collections = ref<Deck[]>([])
  const pending = ref(true)
  const loadingMore = ref(false)
  const error = ref('')
  const loadMoreError = ref('')
  const nextPage = ref(0)
  const hasMore = ref(false)
  let requestVersion = 0

  /**
   * Загружает страницу колод. При `append=true` дописывает элементы
   * и сохраняет уже загруженные колоды по id; устаревшие ответы игнорируются.
   */
  async function fetchPage(append: boolean) {
    const version = ++requestVersion
    const pageNumber = append ? nextPage.value : 0
    pending.value = !append
    loadingMore.value = append
    if (!append) error.value = ''
    loadMoreError.value = ''
    try {
      const page = await api.request(apiEndpoints.decks.list, {
        query: { page: pageNumber, size: PAGE_SIZE, sort: ['updatedAt,desc', 'id,asc'] },
      })
      if (requestVersion !== version) return
      const rows = new Map((append ? collections.value : []).map(deck => [deck.id, deck]))
      for (const deck of page.content ?? []) rows.set(deck.id, deck)
      collections.value = [...rows.values()]
      nextPage.value = pageNumber + 1
      hasMore.value = nextPage.value < page.totalPages
    } catch {
      if (requestVersion === version) {
        if (append) loadMoreError.value = 'Не удалось загрузить следующие коллекции.'
        else error.value = 'Не удалось загрузить коллекции.'
      }
    } finally {
      if (requestVersion === version) {
        pending.value = false
        loadingMore.value = false
      }
    }
  }

  /** Создаёт колоду и обновляет список с первой страницы. */
  async function createDeck(payload: CreateDeckPayload) {
    const deck = await api.request(apiEndpoints.decks.create, { body: payload })
    await fetchPage(false)
    return deck
  }

  return {
    collections, pending, error, loadMoreError, createDeck, hasMore, loadingMore,
    refresh: () => fetchPage(false),
    loadMore: () => !pending.value && !loadingMore.value && hasMore.value ? fetchPage(true) : undefined,
  }
}
