import { useApi } from '~/composables/api/useApi'
import { apiEndpoints } from '~/utils/apiEndpoints'
import type { Deck, CreateDeckPayload } from '~/types/content/deck'

const PAGE_SIZE = 10

export function useWorkspace() {
  const api = useApi()
  const collections = ref<Deck[]>([])
  // Недавние карточки пока не возвращаются API.
  const recentCards = ref<Deck[]>([])
  const pending = ref(true)
  const loadingMore = ref(false)
  const error = ref('')
  const nextPage = ref(0)
  const hasMore = ref(false)
  let requestVersion = 0

  async function fetchPage(append: boolean) {
    const version = ++requestVersion
    const pageNumber = append ? nextPage.value : 0
    pending.value = !append
    loadingMore.value = append
    error.value = ''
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
      if (requestVersion === version) error.value = 'Не удалось загрузить коллекции.'
    } finally {
      if (requestVersion === version) {
        pending.value = false
        loadingMore.value = false
      }
    }
  }

  async function createDeck(payload: CreateDeckPayload) {
    const deck = await api.request(apiEndpoints.decks.create, { body: payload })
    await fetchPage(false)
    return deck
  }

  return {
    collections, recentCards, pending, error, createDeck, hasMore, loadingMore,
    refresh: () => fetchPage(false),
    loadMore: () => !pending.value && !loadingMore.value && hasMore.value ? fetchPage(true) : undefined,
  }
}
