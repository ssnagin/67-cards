<script setup lang="ts">
import AppIcon from '~/components/base/AppIcon.vue'
import StatusBadge from '~/components/ui/StatusBadge.vue'
import { formatEditedAt } from '~/utils/format'
import type { Deck } from '~/types/content/deck'
import { useApi } from '~/composables/api/useApi'
import { apiEndpoints } from '~/utils/apiEndpoints'

const props = defineProps<{ deck: Deck }>()
const emit = defineEmits<{ updated: [deck: Deck]; deleted: [id: string] }>()
const api = useApi()
const mode = ref<'closed' | 'rename' | 'delete'>('closed')
const title = ref('')
const titleInput = ref<HTMLInputElement | null>(null)
const busy = ref(false)
const error = ref('')

const typeInfo = computed(() => {
  if (props.deck.type === 'QUIZ') return { label: 'Викторина', tone: 'teal' as const }
  if (props.deck.type === 'JEOPARDY') return { label: 'Своя игра', tone: 'terracotta' as const }
  return { label: 'Коллекция', tone: 'sage' as const }
})

async function openRename() {
  title.value = props.deck.title
  error.value = ''
  mode.value = 'rename'
  await nextTick()
  titleInput.value?.focus()
  titleInput.value?.select()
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
    error.value = 'Введите название коллекции.'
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
  <article class="retro-card-hover workspace-tile group relative flex min-w-0 flex-col p-5" @keydown.esc="close">
    <!-- Отдельная ссылка покрывает карточку, не вкладывая интерактивные элементы друг в друга. -->
    <NuxtLink
      :to="{ path: `/decks/${deck.id}`, query: { title: deck.title } }"
      class="absolute inset-0 z-0 rounded-card focus-visible:outline focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-focus"
      :aria-label="`Открыть коллекцию «${deck.title}»`"
    />
    <div class="flex items-start justify-between gap-3">
      <span class="grid h-11 w-11 shrink-0 place-items-center rounded-xl border-2 border-teal-200 bg-teal-50 text-teal-700 transition-transform duration-200 group-hover:-rotate-6" aria-hidden="true">
        <AppIcon name="cards" :size="20" />
      </span>
      <StatusBadge :tone="typeInfo.tone">{{ typeInfo.label }}</StatusBadge>
    </div>

    <button
      type="button"
      class="relative z-10 mt-4 min-h-11 self-start break-words text-left text-[19px] font-bold leading-6 text-content transition-colors hover:text-brand-primary focus-visible:outline focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-focus"
      :aria-label="`Переименовать коллекцию «${deck.title}»`"
      :disabled="busy"
      @click="openRename"
    >
      {{ deck.title }}
    </button>
    <p v-if="deck.description" class="mt-1 line-clamp-2 text-sm leading-5 text-muted">{{ deck.description }}</p>
    <p v-else class="mt-1 text-sm italic text-muted/80">Без описания</p>

    <div class="mt-4 flex flex-wrap items-center gap-2 text-[13px] text-muted">
      <span class="inline-flex items-center gap-1.5"><AppIcon name="clock" :size="14" /> {{ formatEditedAt(deck.updatedAt) }}</span>
    </div>

    <div class="relative z-10 mt-auto flex items-center self-start pt-4">
      <button type="button" class="icon-btn hover:!border-danger/40 hover:!text-danger" :aria-label="`Удалить коллекцию «${deck.title}»`" :title="`Удалить коллекцию «${deck.title}»`" :disabled="busy" @click="mode = 'delete'; error = ''">
        <AppIcon name="trash" :size="16" />
      </button>
    </div>

    <Teleport to="body">
      <div v-if="mode === 'rename'" class="fixed inset-0 z-50 flex items-center justify-center bg-navy-950/55 p-4 backdrop-blur-sm" @click.self="close">
        <form role="dialog" aria-modal="true" :aria-labelledby="`rename-heading-${deck.id}`" class="retro-panel w-full max-w-md !shadow-retro-lg animate-pop-in" @submit.prevent="rename">
          <h2 :id="`rename-heading-${deck.id}`" class="heading-display text-xl">Переименовать коллекцию</h2>
          <label :for="`rename-${deck.id}`" class="mb-1.5 mt-4 block text-sm font-semibold">Название коллекции</label>
          <input :id="`rename-${deck.id}`" ref="titleInput" v-model="title" maxlength="200" :disabled="busy" class="retro-field">
          <p v-if="error" class="mt-2 text-sm font-medium text-danger" role="alert">{{ error }}</p>
          <div class="mt-5 flex gap-2">
            <button type="submit" class="btn-primary" :disabled="busy">{{ busy ? 'Сохраняем…' : 'Сохранить' }}</button>
            <button type="button" class="btn-ghost" :disabled="busy" @click="close">Отмена</button>
          </div>
        </form>
      </div>
      <div v-if="mode === 'delete'" class="fixed inset-0 z-50 flex items-center justify-center bg-navy-950/55 p-4 backdrop-blur-sm" @click.self="close">
        <div role="dialog" aria-modal="true" :aria-label="`Удаление коллекции «${deck.title}»`" class="retro-panel w-full max-w-md !shadow-retro-lg animate-pop-in">
          <h2 class="heading-display text-xl text-danger">Удалить коллекцию?</h2>
          <p class="mt-3 leading-6">Коллекция <strong class="break-words">«{{ deck.title }}»</strong> и все её карточки будут удалены. Отменить удаление нельзя.</p>
          <p v-if="error" class="mt-2 text-sm font-medium text-danger" role="alert">{{ error }}</p>
          <div class="mt-5 flex flex-wrap gap-2">
            <button type="button" class="btn-danger-solid" :disabled="busy" @click="remove">{{ busy ? 'Удаляем…' : 'Удалить коллекцию' }}</button>
            <button type="button" class="btn-ghost" :disabled="busy" @click="close">Отмена</button>
          </div>
        </div>
      </div>
    </Teleport>
  </article>
</template>
