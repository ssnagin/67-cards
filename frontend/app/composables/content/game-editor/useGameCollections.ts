/**
 * Коллекции автора (колоды-игры, доступные как этапы) и проверка доступности колод,
 * уже использованных в игре. Generation-счётчики защищают от устаревших ответов
 * при смене пользователя (storageKey) или быстром изменении состава этапов.
 */
import { computed, ref, watch, type ComputedRef } from 'vue'
import { useApi } from '~/composables/api/useApi'
import { apiEndpoints } from '~/utils/apiEndpoints'
import type { Deck } from '~/types/content/deck'
import type { GameStage } from '~/types/content/game'

/**
 * Composable списка коллекций и статусов колод, привязанных к этапам.
 * Возвращает списки коллекций, карту по id, статусы доступности и действия загрузки.
 */
export function useGameCollections(options: {
  stages: () => readonly GameStage[]
  storageKey: ComputedRef<string | null>
}) {
  const api = useApi()
  const collections = ref<Deck[]>([])
  const loadingCollections = ref(false)
  const loadedCollections = ref(false)
  const collectionsError = ref('')
  const deckStatuses = ref<Record<string, 'checking' | 'available' | 'unavailable' | 'unknown'>>({})
  const adding = ref(false)
  // Generation для параллельных проверок доступности колод: после смены пользователя
  // или состава этапов поздние ответы не должны переписать свежие статусы.
  let deckCheckGeneration = 0

  const collectionsById = computed(() => new Map(collections.value.map(deck => [deck.id, deck])))
  // Уже выбранные в этапах колоды скрываем из списка «доступных для добавления».
  const availableCollections = computed(() => {
    const selectedIds = new Set(options.stages().map(stage => stage.deckId))
    return collections.value.filter(deck => !selectedIds.has(deck.id))
  })

  /** Загружает все страницы колод автора (постранично, только QUIZ/JEOPARDY) в collections. */
  async function loadCollections() {
    if (loadingCollections.value || !options.storageKey.value) return
    // Фиксируем ключ пользователя: за время долгой постраничной загрузки он мог смениться —
    // тогда результат уже не наш и применять его нельзя.
    const key = options.storageKey.value
    loadingCollections.value = true
    collectionsError.value = ''
    try {
      const all: Deck[] = []
      let pageNumber = 0
      let totalPages: number
      do {
        const page = await api.request(apiEndpoints.decks.list, {
          query: { page: pageNumber, size: 100, sort: ['title,asc', 'id,asc'] },
        })
        all.push(...page.content.filter(deck => deck.type === 'QUIZ' || deck.type === 'JEOPARDY'))
        totalPages = page.totalPages
        pageNumber++
      } while (pageNumber < totalPages)
      if (key !== options.storageKey.value) return
      // Дедупликация по id: страницы могли пересечься при изменениях на сервере.
      collections.value = [...new Map(all.map(deck => [deck.id, deck])).values()]
      loadedCollections.value = true
    } catch {
      if (key === options.storageKey.value) collectionsError.value = 'Не удалось загрузить коллекции.'
    } finally {
      if (key === options.storageKey.value) loadingCollections.value = false
    }
  }

  function toggleCollections() {
    adding.value = !adding.value
    if (adding.value) void loadCollections()
  }

  function resetCollections() {
    collections.value = []
    loadedCollections.value = false
    loadingCollections.value = false
  }

  // Список автора не включает чужие публичные коллекции; доступ проверяем отдельно.
  watch(options.storageKey, () => {
    resetCollections()
    void loadCollections()
  }, { immediate: true, flush: 'sync' })

  // Проверка доступности колод, привязанных к этапам: 403/404 — недоступна,
  // прочая ошибка — unknown (не считаем её потерей доступа). Результаты применяются
  // только пока generation и storageKey не изменились.
  watch([() => options.stages().map(stage => stage.deckId ?? '').join('|'), options.storageKey], async () => {
    const generation = ++deckCheckGeneration
    const key = options.storageKey.value
    const ids = [...new Set(options.stages().map(stage => stage.deckId).filter((id): id is string => !!id))]
    deckStatuses.value = Object.fromEntries(ids.map(id => [id, 'checking']))
    await Promise.all(ids.map(async id => {
      try {
        const deck = await api.request(apiEndpoints.decks.get(id))
        if (generation === deckCheckGeneration && key === options.storageKey.value) {
          deckStatuses.value[id] = deck.type === 'QUIZ' ? 'available' : 'unavailable'
        }
      } catch (failure) {
        if (generation === deckCheckGeneration && key === options.storageKey.value) {
          const status = (failure as { statusCode?: number }).statusCode
          deckStatuses.value[id] = status === 403 || status === 404 ? 'unavailable' : 'unknown'
        }
      }
    }))
  }, { immediate: true })

  return {
    collections,
    collectionsById,
    availableCollections,
    deckStatuses,
    loadingCollections,
    loadedCollections,
    collectionsError,
    adding,
    loadCollections,
    toggleCollections,
    resetCollections,
  }
}
