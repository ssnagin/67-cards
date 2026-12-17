<script setup lang="ts">
import AppHeader from '~/components/workspace/AppHeader.vue'
import AppIcon from '~/components/base/AppIcon.vue'
import CollectionCard from '~/components/workspace/CollectionCard.vue'
import DeckCreateDialog from '~/components/workspace/DeckCreateDialog.vue'
import PageHeader from '~/components/ui/PageHeader.vue'
import EmptyState from '~/components/ui/EmptyState.vue'
import InlineAlert from '~/components/ui/InlineAlert.vue'
import useAppAuth from '~/composables/auth/useAppAuth'
import { useWorkspace } from '~/composables/content/useWorkspace'
import auth from '~/middleware/auth/auth'
import type { Deck } from '~/types/content/deck'

definePageMeta({ layout: 'default', middleware: auth })
useHead({ title: '67 Cards — Мои карточки' })

const { user } = useAppAuth()
const { collections, pending, error, refresh, hasMore, loadingMore, loadMore, loadMoreError } = useWorkspace()

const query = ref('')
const creating = ref(false)
const notice = ref('')
let noticeTimer: ReturnType<typeof setTimeout> | undefined

const filtered = computed(() => {
  const q = query.value.trim().toLocaleLowerCase('ru')
  return q ? collections.value.filter(deck => deck.title.toLocaleLowerCase('ru').includes(q) || (deck.description ?? '').toLocaleLowerCase('ru').includes(q)) : collections.value
})

function showNotice(message: string) {
  notice.value = message
  clearTimeout(noticeTimer)
  noticeTimer = setTimeout(() => { notice.value = '' }, 5000)
}
onBeforeUnmount(() => clearTimeout(noticeTimer))

function collectionUpdated(deck: Deck) {
  collections.value = collections.value.map(item => item.id === deck.id ? deck : item)
  showNotice(`Коллекция «${deck.title}» переименована.`)
}
function collectionDeleted(id: string) {
  const deck = collections.value.find(item => item.id === id)
  collections.value = collections.value.filter(item => item.id !== id)
  showNotice(`Коллекция «${deck?.title ?? ''}» удалена.`)
  void refresh()
}
function onCreated() {
  creating.value = false
  showNotice('Коллекция создана.')
  void refresh()
}

onMounted(() => { void refresh() })
</script>

<template>
  <div class="min-h-dvh">
    <AppHeader />

    <main class="mx-auto w-full max-w-[1312px] px-4 pb-20 pt-8 sm:px-8 lg:px-16">
      <PageHeader
        eyebrow="Рабочее пространство"
        :title="`Мои карточки`"
        :subtitle="`${user?.username ? user.username + ', здесь' : 'Здесь'} хранятся ваши коллекции: обычные наборы для повторения, викторины и «Своя игра».`"
      >
        <template #actions>
          <button type="button" class="btn-primary" @click="creating = true">
            <AppIcon name="plus" :size="16" /> Создать коллекцию
          </button>
        </template>
      </PageHeader>

      <div class="mt-8 flex flex-wrap items-center gap-3">
        <label class="relative min-w-0 flex-1 basis-64">
          <span class="sr-only">Поиск по коллекциям</span>
          <AppIcon name="eye" :size="16" class="pointer-events-none absolute left-3.5 top-1/2 -translate-y-1/2 text-muted" />
          <input v-model="query" type="search" class="retro-field !pl-10" placeholder="Поиск по коллекциям">
        </label>
        <p v-if="!pending && !error" class="shrink-0 text-sm font-semibold text-muted" role="status">
          {{ filtered.length }} {{ filtered.length === 1 ? 'коллекция' : (filtered.length >= 2 && filtered.length <= 4) ? 'коллекции' : 'коллекций' }}
          <span v-if="hasMore" class="font-normal">· показаны первые</span>
        </p>
      </div>

      <div v-if="pending" class="mt-6 grid gap-4 sm:grid-cols-2 lg:grid-cols-3" role="status" aria-label="Загрузка коллекций">
        <div v-for="i in 6" :key="i" class="retro-card p-5">
          <div class="flex items-center justify-between"><div class="skeleton h-11 w-11 !rounded-xl" /><div class="skeleton h-6 w-24 !rounded-full" /></div>
          <div class="skeleton mt-4 h-6 w-3/4" />
          <div class="skeleton mt-2 h-4 w-1/2" />
          <div class="skeleton mt-6 h-11 w-full" />
        </div>
      </div>

      <InlineAlert v-else-if="error" tone="error" class="mt-6" title="Не удалось загрузить коллекции">
        {{ error }}
        <template #actions><button type="button" class="btn-secondary !min-h-9 !px-3 !py-1.5" @click="refresh">Повторить</button></template>
      </InlineAlert>

      <EmptyState
        v-else-if="!collections.length"
        class="mt-8"
        title="Коллекций пока нет"
        text="Создайте первую коллекцию: можно начать с готового шаблона или с пустого набора. Игровые коллекции потом используются в викторине и «Своей игре»."
        icon="cards"
      >
        <button type="button" class="btn-primary" @click="creating = true"><AppIcon name="plus" :size="16" /> Создать коллекцию</button>
      </EmptyState>

      <EmptyState
        v-else-if="!filtered.length"
        class="mt-8"
        title="Ничего не нашлось"
        :text="`По запросу «${query.trim()}» коллекций нет. Попробуйте изменить запрос.`"
        icon="help"
      >
        <button type="button" class="btn-secondary" @click="query = ''">Сбросить поиск</button>
      </EmptyState>

      <template v-else>
        <ul class="mt-6 grid gap-4 sm:grid-cols-2 lg:grid-cols-3">
          <li v-for="deck in filtered" :key="deck.id" class="min-w-0 animate-fade-up">
            <CollectionCard :deck="deck" @updated="collectionUpdated" @deleted="collectionDeleted" />
          </li>
        </ul>
        <div class="mt-8 flex flex-col items-center gap-2">
          <InlineAlert v-if="loadMoreError" tone="error" class="w-full max-w-xl">{{ loadMoreError }} <button type="button" class="link" @click="loadMore">Повторить</button></InlineAlert>
          <button v-if="hasMore" type="button" class="btn-secondary" :disabled="pending || loadingMore" @click="loadMore">
            {{ loadingMore ? 'Загружаем…' : 'Показать больше коллекций' }}
          </button>
        </div>
      </template>
    </main>

    <DeckCreateDialog v-if="creating" @close="creating = false" @created="onCreated" />

    <div v-if="notice" class="fixed bottom-6 right-6 z-50 max-w-sm animate-pop-in rounded-card border-2 border-sage-400 bg-surface px-4 py-3 text-sm font-semibold text-content shadow-retro-lg" role="status">{{ notice }}</div>
  </div>
</template>
