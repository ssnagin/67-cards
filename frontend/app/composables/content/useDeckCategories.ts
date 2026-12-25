import { useApi } from '~/composables/api/useApi'
import { apiEndpoints, type DeckCategory } from '~/utils/apiEndpoints'

export function useDeckCategories(deckId: string, showToast: (message: string) => void) {
  const api = useApi()
  const categories = ref<DeckCategory[]>([])
  const categoryTitle = ref('')
  const categorySearch = ref('')
  const categoryBusy = ref(false)
  const categoryTimers = new Map<string, ReturnType<typeof setTimeout>>()
  const categoryRequests = new Map<string, Promise<unknown>>()
  const categoryDirtyIds = ref<Set<string>>(new Set())
  const hasPendingCategoryTitles = computed(() => categoryDirtyIds.value.size > 0)

  const visibleCategories = computed(() =>
    categories.value.filter(category =>
      category.title.toLocaleLowerCase('ru').includes(categorySearch.value.trim().toLocaleLowerCase('ru'))
    )
  )

  async function list() {
    categories.value = await api.request(apiEndpoints.categories(deckId).list)
  }

  async function addCategory(title: string) {
    const category = await api.request(apiEndpoints.categories(deckId).create, { body: { title } })
    categories.value = [...categories.value, category]
  }

  async function createCategory() {
    const title = categoryTitle.value.trim()
    if (!title || categoryBusy.value) return
    categoryBusy.value = true
    try {
      await addCategory(title)
      categoryTitle.value = ''
    } catch {
      showToast('Не удалось создать категорию.')
    } finally {
      categoryBusy.value = false
    }
  }

  function renameCategory(category: DeckCategory, title: string) {
    categories.value = categories.value.map(item => item.id === category.id ? { ...item, title } : item)
    categoryDirtyIds.value = new Set([...categoryDirtyIds.value, category.id])
    clearTimeout(categoryTimers.get(category.id))
    const timer = setTimeout(async () => {
      if (!title.trim()) {
        showToast('Название категории не может быть пустым.')
        return
      }
      const request = (categoryRequests.get(category.id) ?? Promise.resolve()).catch(() => undefined).then(() => api.request(apiEndpoints.categories(deckId).rename(category.id), { body: { title: title.trim() } }))
      categoryRequests.set(category.id, request)
      try {
        await request
        if (categoryTimers.get(category.id) === timer) {
          categoryTimers.delete(category.id)
          categoryDirtyIds.value = new Set([...categoryDirtyIds.value].filter(value => value !== category.id))
        }
      } catch {
        showToast('Не удалось сохранить название категории.')
      } finally {
        if (categoryRequests.get(category.id) === request) {
          categoryRequests.delete(category.id)
        }
      }
    }, 800)
    categoryTimers.set(category.id, timer)
  }

  async function flushCategoryTitles() {
    for (const [id, timer] of categoryTimers) {
      clearTimeout(timer)
      const category = categories.value.find(item => item.id === id)
      if (!category || !category.title.trim()) {
        showToast('Введите название категории.')
        return false
      }
      try {
        await categoryRequests.get(id)?.catch(() => undefined)
        await api.request(apiEndpoints.categories(deckId).rename(id), { body: { title: category.title.trim() } })
        if (categoryTimers.get(id) === timer) {
          categoryTimers.delete(id)
          categoryDirtyIds.value = new Set([...categoryDirtyIds.value].filter(value => value !== id))
        }
      } catch {
        showToast('Не удалось сохранить название категории.')
        return false
      }
    }
    return categoryTimers.size === 0
  }

  async function moveCategory(category: DeckCategory, offset: number) {
    if (categoryBusy.value || !(await flushCategoryTitles())) return
    const items = [...categories.value]
    const from = items.findIndex(item => item.id === category.id)
    const to = from + offset
    if (from < 0 || to < 0 || to >= items.length) return
    const [item] = items.splice(from, 1)
    if (!item) return
    items.splice(to, 0, item)
    categoryBusy.value = true
    try {
      categories.value = await api.request(apiEndpoints.categories(deckId).reorder, { body: { ids: items.map(value => value.id) } })
    } catch {
      showToast('Не удалось изменить порядок категорий.')
    } finally {
      categoryBusy.value = false
    }
  }

  async function removeCategory(category: DeckCategory) {
    categoryBusy.value = true
    try {
      await api.request(apiEndpoints.categories(deckId).delete(category.id))
      categories.value = categories.value.filter(item => item.id !== category.id)
    } catch (cause) {
      showToast((cause as { data?: { message?: string } }).data?.message || 'Не удалось удалить категорию.')
    } finally {
      categoryBusy.value = false
    }
  }

  onBeforeUnmount(() => {
    for (const timer of categoryTimers.values()) {
      clearTimeout(timer)
    }
  })

  return {
    categories,
    categoryTitle,
    categorySearch,
    categoryBusy,
    categoryDirtyIds,
    hasPendingCategoryTitles,
    visibleCategories,
    list,
    addCategory,
    createCategory,
    renameCategory,
    flushCategoryTitles,
    moveCategory,
    removeCategory,
  }
}
