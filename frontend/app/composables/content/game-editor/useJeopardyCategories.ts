/**
 * Категории «Своей игры» внутри формы этапа: загрузка карточек каждой категории-колоды,
 * добавление, перемещение и удаление категорий. Generation-счётчик отбрасывает
 * устаревшие ответы загрузки карточек при быстрой смене категорий.
 */
import { ref, watch, type ComputedRef, type Ref } from 'vue'
import { useApi } from '~/composables/api/useApi'
import { apiEndpoints } from '~/utils/apiEndpoints'
import type { Card } from '~/types/content/card'
import type { Deck } from '~/types/content/deck'
import type { GameStage } from '~/types/content/game'
import { createJeopardyCategory } from '~/utils/game-editor/stageFactories'
import { moveItemBy } from '~/utils/game-editor/stageOrder'

/**
 * Composable категорий jeopardy-этапа.
 * Возвращает состояние пикера категорий, кэш карточек и действия управления категориями.
 */
export function useJeopardyCategories(options: {
  stageForm: Ref<GameStage | undefined>
  collectionsById: ComputedRef<Map<string, Deck>>
  onError: (message: string) => void
}) {
  const api = useApi()
  const categoryDeck = ref('')
  const categoryPickerOpen = ref(false)
  const categorySearch = ref('')
  const categoryCards = ref<Record<string, Card[]>>({})
  const categoryCardErrors = ref<Record<string, boolean>>({})
  const categoryLoading = ref(false)
  // Generation для параллельной загрузки карточек категорий: при изменении состава
  // категорий поздний ответ старой загрузки не должен затереть свежий кэш.
  let categoryCardsGeneration = 0

  // Состав категорий изменился — заново грузим карточки всех её колод параллельно;
  // кэш очищается целиком, т.к. набор колод уже другой.
  watch(() => options.stageForm.value?.jeopardy?.categories.map(category => category.deckId).join('|'), async () => {
    const generation = ++categoryCardsGeneration
    const ids = [...new Set(options.stageForm.value?.jeopardy?.categories.map(category => category.deckId) ?? [])]
    categoryCards.value = {}
    categoryCardErrors.value = {}
    await Promise.all(ids.map(async deckId => {
      try {
        const cards = await api.request(apiEndpoints.cards(deckId).list)
        if (generation === categoryCardsGeneration) categoryCards.value = { ...categoryCards.value, [deckId]: cards }
      } catch {
        if (generation === categoryCardsGeneration) categoryCardErrors.value = { ...categoryCardErrors.value, [deckId]: true }
      }
    }))
  }, { immediate: true })

  function moveCategory(index: number, direction: number) {
    const form = options.stageForm.value
    if (!form?.jeopardy) return
    form.jeopardy.categories = moveItemBy(form.jeopardy.categories, index, direction)
  }

  function removeCategory(index: number) {
    options.stageForm.value?.jeopardy?.categories.splice(index, 1)
  }

  /** Добавляет категорию из выбранной колоды; карточки загружаются с сервера перед добавлением. */
  async function addCategory() {
    if (!options.stageForm.value?.jeopardy || !categoryDeck.value || categoryLoading.value) return
    // Запоминаем id этапа: пока идёт запрос, пользователь мог закрыть форму
    // или открыть другой этап — результат тогда не применяем.
    const deckId = categoryDeck.value
    const stageId = options.stageForm.value.id
    categoryLoading.value = true
    try {
      const cards = await api.request(apiEndpoints.cards(deckId).list)
      // Защита от устаревшей вставки: этап должен всё ещё быть открыт и быть jeopardy.
      if (options.stageForm.value?.id !== stageId || !options.stageForm.value.jeopardy) return
      if (!cards.length) { options.onError('В коллекции нет карточек.'); return }
      const deck = options.collectionsById.value.get(deckId)
      options.stageForm.value.jeopardy.categories.push(createJeopardyCategory({ id: deckId, title: deck?.title ?? 'Категория' }, cards))
      categoryDeck.value = ''
    } catch {
      options.onError('Не удалось загрузить карточки категории. Проверьте доступ и повторите.')
    } finally {
      categoryLoading.value = false
    }
  }

  function openCategoryPicker() {
    categoryPickerOpen.value = true
  }

  function chooseCategoryDeck(deckId: string) {
    categoryDeck.value = deckId
    categoryPickerOpen.value = false
  }

  return {
    categoryDeck,
    categoryPickerOpen,
    categorySearch,
    categoryCards,
    categoryCardErrors,
    categoryLoading,
    moveCategory,
    removeCategory,
    addCategory,
    openCategoryPicker,
    chooseCategoryDeck,
  }
}
