import useAppAuth from '~/composables/auth/useAppAuth'

export const gameStageTypes = ['Викторина', 'Своя игра', 'Рынок прогнозов', 'Аукцион', 'Кейс', 'Рулетка'] as const
export type GameStageType = typeof gameStageTypes[number]
export type GameDraft = {
  id: string
  title: string
  updatedAt: string
  stages: { id: string; type: GameStageType; title: string }[]
}

export function useGameDrafts() {
  const { user } = useAppAuth()
  const drafts = ref<GameDraft[]>([])
  const error = ref('')
  const storageKey = computed(() => user.value ? `67cards:game-drafts:${user.value.id}` : null)

  function load() {
    drafts.value = []
    error.value = ''
    if (!storageKey.value) return
    try {
      drafts.value = JSON.parse(localStorage.getItem(storageKey.value) ?? '[]')
    } catch {
      error.value = 'Не удалось прочитать черновики игр в этом браузере.'
    }
  }

  function save(draft: GameDraft) {
    if (!storageKey.value) return false
    const next = [{ ...draft, updatedAt: new Date().toISOString() }, ...drafts.value.filter(item => item.id !== draft.id)]
    try {
      localStorage.setItem(storageKey.value, JSON.stringify(next))
      drafts.value = next
      error.value = ''
      return true
    } catch {
      error.value = 'Не удалось сохранить черновик в этом браузере.'
      return false
    }
  }

  function create() {
    const draft: GameDraft = { id: crypto.randomUUID(), title: 'Новая игра', updatedAt: '', stages: [] }
    return save(draft) ? draft : undefined
  }

  onMounted(() => {
    load()
    watch(storageKey, load)
  })
  return { drafts, error, create, save }
}
