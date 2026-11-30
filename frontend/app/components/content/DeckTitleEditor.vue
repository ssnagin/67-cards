<script setup lang="ts">
import { useApi } from '~/composables/api/useApi'
import { apiEndpoints } from '~/utils/apiEndpoints'
import type { Deck } from '~/types/content/deck'

const props = defineProps<{ deck: Deck }>()
const emit = defineEmits<{ saved: [deck: Deck] }>()
const api = useApi()
const title = ref(props.deck.title)
const saving = ref(false)
const error = ref('')

// Не заменяем ввод, пока пользователь редактирует название.
watch(() => props.deck.id, () => {
  title.value = props.deck.title
  error.value = ''
})

async function save() {
  const value = title.value.trim()
  if (!value) {
    error.value = 'Укажите название коллекции.'
    return
  }
  if (value.length > 200) {
    error.value = 'Название не должно превышать 200 символов.'
    return
  }
  if (saving.value) return
  if (value === props.deck.title) {
    title.value = value
    error.value = ''
    return
  }
  saving.value = true
  error.value = ''
  try {
    // Обновляем только название, не перезаписывая настройки коллекции.
    const updated = await api.request(apiEndpoints.decks.update(props.deck.id), {
      body: { title: value },
    })
    title.value = updated.title
    emit('saved', updated)
  } catch {
    error.value = 'Не удалось сохранить название. Попробуйте ещё раз.'
  } finally {
    saving.value = false
  }
}
</script>

<template>
  <form class="mb-3" @submit.prevent="save">
    <label for="deck-title" class="sr-only">Название коллекции</label>
    <div class="flex items-start gap-2">
      <input id="deck-title" v-model="title" type="text" maxlength="200" required :disabled="saving" :aria-invalid="!!error" :aria-describedby="error ? 'deck-title-error' : undefined" class="min-h-11 min-w-0 flex-1 rounded-control bg-transparent text-3xl font-semibold text-content focus-visible:outline focus-visible:outline-2 focus-visible:outline-focus disabled:opacity-50" @input="error = ''">
      <button type="submit" :disabled="saving || !title.trim() || title.trim() === deck.title" class="min-h-11 rounded-control px-3 text-sm font-semibold text-link focus-visible:outline focus-visible:outline-2 focus-visible:outline-focus disabled:opacity-50">{{ saving ? 'Сохраняем…' : 'Сохранить' }}</button>
    </div>
    <p v-if="error" id="deck-title-error" class="mt-2 text-sm text-danger" role="alert">{{ error }}</p>
  </form>
</template>
