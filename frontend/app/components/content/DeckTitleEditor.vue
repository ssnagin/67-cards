<script setup lang="ts">
import { useApi } from '~/composables/api/useApi'
import { apiEndpoints } from '~/utils/apiEndpoints'
import type { Deck } from '~/types/content/deck'

type SyncStatus = 'saved' | 'saving' | 'error' | 'dirty'
const props = defineProps<{ deck: Deck }>()
const emit = defineEmits<{ saved: [deck: Deck], 'sync-status': [status: SyncStatus] }>()
const api = useApi()
const title = ref(props.deck.title)
const error = ref('')
const errorVisible = ref(false)
let errorTimer: ReturnType<typeof setTimeout> | undefined
watch(error, (message) => {
  clearTimeout(errorTimer)
  errorVisible.value = !!message
  if (message) errorTimer = setTimeout(() => { errorVisible.value = false }, 5000)
})
const status = ref<SyncStatus>('saved')
let persistedTitle = props.deck.title
let timer: ReturnType<typeof setTimeout> | undefined
let inFlight = false
let ready = false
let generation = 0
let disposed = false

function setStatus(value: SyncStatus) {
  status.value = value
  emit('sync-status', value)
}

// Внешнее переименование обновляет поле, когда локальная правка завершена.
watch(() => props.deck.title, (value) => {
  if (status.value === 'saved') {
    title.value = value
    persistedTitle = value
  }
})

// Ответ прежней коллекции не должен затереть новый ввод.
watch(() => props.deck.id, () => {
  generation++
  clearTimeout(timer)
  ready = false
  title.value = props.deck.title
  persistedTitle = props.deck.title
  error.value = ''
  setStatus('saved')
})

function scheduleSave() {
  clearTimeout(timer)
  ready = false
  error.value = ''
  const value = title.value.trim()
  if (!value || value.length > 200) {
    error.value = !value ? 'Укажите название коллекции.' : 'Название не должно превышать 200 символов.'
    setStatus('error')
    return
  }
  // При незавершённом запросе даже возврат к прежнему названию требует проверки.
  if (value === persistedTitle && !inFlight) {
    setStatus('saved')
    return
  }
  setStatus('dirty')
  timer = setTimeout(() => {
    ready = true
    void save()
  }, 600)
}

async function save() {
  if (inFlight || !ready || disposed) return
  const value = title.value.trim()
  if (!value || value.length > 200) return
  ready = false
  if (value === persistedTitle) {
    setStatus('saved')
    return
  }
  const requestGeneration = generation
  const deckId = props.deck.id
  inFlight = true
  setStatus('saving')
  try {
    // Запросы последовательны, а ответ не заменяет ввод пользователя.
    const updated = await api.request(apiEndpoints.decks.update(deckId), { body: { title: value } })
    if (disposed || requestGeneration !== generation) return
    persistedTitle = updated.title
    emit('saved', updated)
    if (title.value.trim() === persistedTitle) {
      clearTimeout(timer)
      ready = false
      error.value = ''
      setStatus('saved')
    } else if (!title.value.trim() || title.value.trim().length > 200) {
      setStatus('error')
    } else {
      setStatus('dirty')
    }
  } catch {
    if (disposed || requestGeneration !== generation) return
    if (title.value.trim() !== value) {
      // A newer draft must still be sent after an older request fails.
      scheduleSave()
    } else {
      error.value = 'Не удалось сохранить название. Измените его или повторите попытку.'
      setStatus('error')
      ready = false
      clearTimeout(timer)
    }
  } finally {
    inFlight = false
    if (!disposed && ready) void save()
  }
}

function restore() {
  clearTimeout(timer)
  title.value = props.deck.title
  persistedTitle = props.deck.title
  error.value = ''
  if (inFlight) scheduleSave()
  else setStatus('saved')
}

function retry() {
  if (status.value !== 'error') return
  if (title.value.trim()) scheduleSave()
  else restore()
}

defineExpose({ retry })
onMounted(() => emit('sync-status', status.value))
onBeforeUnmount(() => {
  disposed = true
  clearTimeout(timer)
  clearTimeout(errorTimer)
})
</script>

<template>
  <div class="mb-3">
    <label for="deck-title" class="sr-only">Название коллекции</label>
    <input id="deck-title" v-model="title" type="text" maxlength="200" required :aria-invalid="!!error" :aria-describedby="error && errorVisible ? 'deck-title-error' : undefined" class="min-h-11 w-full min-w-0 rounded-control bg-transparent text-3xl font-semibold text-content focus-visible:outline focus-visible:outline-2 focus-visible:outline-focus" @input="scheduleSave">
    <p v-if="error && errorVisible" id="deck-title-error" class="fixed bottom-6 right-6 z-50 max-w-sm rounded-control border border-divider bg-raised p-4 text-sm text-content shadow-lg" role="alert">
      {{ error }}
      <button v-if="title.trim()" type="button" class="underline focus-visible:outline focus-visible:outline-2 focus-visible:outline-focus" @click="retry">Повторить</button>
      <button type="button" class="ml-2 underline focus-visible:outline focus-visible:outline-2 focus-visible:outline-focus" @click="restore">Отменить изменение</button>
    </p>
  </div>
</template>
