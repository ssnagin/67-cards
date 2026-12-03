<script setup lang="ts">
import AppIcon from '~/components/base/AppIcon.vue'
import { formatEditedAt } from '~/utils/format'
import type { Deck } from '~/types/content/deck'
import { useApi } from '~/composables/api/useApi'
import { apiEndpoints } from '~/utils/apiEndpoints'

const props = defineProps<{ deck: Deck; owner?: string }>()
const emit = defineEmits<{ updated: [deck: Deck]; deleted: [id: string] }>()
const api = useApi()
const mode = ref<'closed' | 'menu' | 'rename' | 'delete'>('closed')
const title = ref('')
const busy = ref(false)
const error = ref('')

function openRename() {
  title.value = props.deck.title
  error.value = ''
  mode.value = 'rename'
}

function close() {
  if (!busy.value) {
    mode.value = 'closed'
    error.value = ''
  }
}

async function rename() {
  if (busy.value) return
  const trimmed = title.value.trim()
  if (!trimmed) {
    error.value = 'Укажите название коллекции.'
    return
  }
  busy.value = true
  error.value = ''
  try {
    const deck = await api.request(apiEndpoints.decks.update(props.deck.id), { body: { title: trimmed } })
    emit('updated', deck)
    mode.value = 'closed'
  } catch {
    error.value = 'Не удалось переименовать коллекцию. Попробуйте ещё раз.'
  } finally {
    busy.value = false
  }
}

async function remove() {
  if (busy.value) return
  busy.value = true
  error.value = ''
  try {
    await api.request({ ...apiEndpoints.decks.get(props.deck.id), method: 'DELETE' })
    emit('deleted', props.deck.id)
  } catch {
    error.value = 'Не удалось удалить коллекцию. Попробуйте ещё раз.'
  } finally {
    busy.value = false
  }
}
</script>

<template>
  <tr class="border-t border-divider/70" @keydown.esc="close">
    <td class="px-3 py-1.5 sm:px-4">
      <NuxtLink :to="{ path: `/decks/${deck.id}`, query: { title: deck.title } }" class="flex min-h-11 items-center gap-3 rounded-control font-medium hover:text-link focus-visible:outline focus-visible:outline-2 focus-visible:outline-focus">
        <span class="grid h-8 w-8 shrink-0 place-items-center rounded-control bg-raised text-link">
          <AppIcon name="cards" :size="16" />
        </span>
        <span class="min-w-0 break-words">{{ deck.title }}</span>
      </NuxtLink>
    </td>
    <td class="hidden px-3 text-muted sm:table-cell"><time :datetime="deck.updatedAt">{{ formatEditedAt(deck.updatedAt) }}</time></td>
    <td class="hidden break-words px-3 text-muted md:table-cell">{{ owner ?? '—' }}</td>
    <td class="relative px-2 text-right sm:px-4">
      <button
        type="button"
        class="inline-grid h-11 w-11 place-items-center rounded-control text-muted hover:bg-raised hover:text-content focus-visible:outline focus-visible:outline-2 focus-visible:outline-focus"
        :aria-label="`Настройки коллекции «${deck.title}»`"
        :disabled="busy"
        :aria-expanded="mode === 'menu'"
        @click="mode = mode === 'menu' ? 'closed' : 'menu'; error = ''"
      >
        <AppIcon name="ellipsis-vertical" :size="18" />
      </button>
      <div v-if="mode === 'menu'" class="absolute right-2 top-12 z-10 w-56 rounded-control border border-divider bg-surface p-2 shadow-lg">
        <button type="button" class="min-h-11 w-full rounded-control px-3 text-left text-content hover:bg-raised focus-visible:outline focus-visible:outline-2 focus-visible:outline-focus" @click="openRename">Переименовать</button>
        <button type="button" class="min-h-11 w-full rounded-control px-3 text-left text-danger hover:bg-raised focus-visible:outline focus-visible:outline-2 focus-visible:outline-focus" @click="mode = 'delete'">Удалить</button>
      </div>
    </td>
    <Teleport to="body">
      <div v-if="mode === 'rename'" class="fixed inset-0 z-50 flex items-center justify-center bg-black/70 p-4" @click.self="close" @keydown.esc="close">
        <form role="dialog" aria-modal="true" :aria-labelledby="`rename-heading-${deck.id}`" class="w-full max-w-md rounded-control border border-divider bg-surface p-6 shadow-lg" @submit.prevent="rename">
          <h2 :id="`rename-heading-${deck.id}`" class="mb-4 text-xl font-semibold">Переименовать коллекцию</h2>
          <label :for="`rename-${deck.id}`" class="mb-2 block text-content">Название коллекции</label>
          <input :id="`rename-${deck.id}`" v-model="title" maxlength="200" :disabled="busy" class="min-h-11 w-full rounded-control border border-divider bg-canvas px-3 text-content focus-visible:outline focus-visible:outline-2 focus-visible:outline-focus">
          <p v-if="error" class="mt-2 text-danger" role="alert">{{ error }}</p>
          <div class="mt-3 flex gap-3">
            <button type="submit" :disabled="busy" class="min-h-11 rounded-control bg-brand-primary px-4 text-content disabled:opacity-60">{{ busy ? 'Сохраняем…' : 'Сохранить' }}</button>
            <button type="button" :disabled="busy" class="min-h-11 px-4 text-muted" @click="close">Отмена</button>
          </div>
        </form>
      </div>
      <div v-if="mode === 'delete'" class="fixed inset-0 z-50 flex items-center justify-center bg-black/70 p-4" @click.self="close" @keydown.esc="close">
        <div role="dialog" aria-modal="true" :aria-label="`Удаление коллекции «${deck.title}»`" class="w-full max-w-md rounded-control border border-divider bg-surface p-6 shadow-lg">
          <p class="text-content">Удалить коллекцию «{{ deck.title }}» и все её карточки? Это действие нельзя отменить.</p>
          <p v-if="error" class="mt-2 text-danger" role="alert">{{ error }}</p>
          <div class="mt-3 flex gap-3">
            <button type="button" :disabled="busy" class="min-h-11 rounded-control border border-danger px-4 text-danger disabled:opacity-60" @click="remove">{{ busy ? 'Удаляем…' : 'Удалить коллекцию' }}</button>
            <button type="button" :disabled="busy" class="min-h-11 px-4 text-muted" @click="close">Отмена</button>
          </div>
        </div>
      </div>
    </Teleport>
  </tr>
</template>
