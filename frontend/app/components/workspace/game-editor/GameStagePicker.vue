<script setup lang="ts">
import AppIcon from '~/components/base/AppIcon.vue'
import StatusBadge from '~/components/ui/StatusBadge.vue'
import type { Deck } from '~/types/content/deck'

defineProps<{
  adding: boolean
  pending: boolean
  stageDirty: boolean
  loadingCollections: boolean
  collections: Deck[]
  availableCollections: Deck[]
  collectionsError: string
  categoryLoading: boolean
}>()
const emit = defineEmits<{
  toggleCollections: []
  loadCollections: []
  addCollection: [deckId: string]
  addMarket: []
  addAuction: []
  addRoulette: []
  addCase: []
}>()
</script>

<template>
  <section class="retro-panel mt-6" aria-labelledby="add-stage-heading">
    <h2 id="add-stage-heading" class="heading-display text-xl">Добавить этап</h2>

    <div class="mt-4 rounded-control border-2 border-dashed border-divider bg-canvas p-4">
      <button
        type="button"
        class="btn-secondary w-full !justify-between"
        :disabled="pending || stageDirty"
        :aria-expanded="adding"
        @click="emit('toggleCollections')"
      >
        <span class="inline-flex items-center gap-2"><AppIcon name="cards" :size="16" /> Из коллекции: викторина или «Своя игра»</span>
        <AppIcon :name="adding ? 'chevron-up' : 'chevron-down'" :size="15" />
      </button>
      <div v-if="adding" class="mt-3">
        <p v-if="loadingCollections" class="flex items-center gap-2 text-sm text-muted" role="status"><span class="skeleton h-4 w-4 !rounded-full" /> Загружаем коллекции…</p>
        <div v-else-if="collectionsError" class="flex flex-wrap items-center gap-2 text-sm font-semibold text-danger" role="alert">
          <span>{{ collectionsError }}</span>
          <button type="button" class="btn-secondary !min-h-9 !px-3 !py-1.5" @click="emit('loadCollections')">Повторить</button>
        </div>
        <p v-else-if="!availableCollections.length" class="text-sm text-muted">{{ collections.length ? 'Все доступные игровые коллекции уже добавлены в сценарий.' : 'У вас пока нет игровых коллекций. Создайте коллекцию на вкладке «Мои карточки».' }}</p>
        <ul v-else class="grid gap-2 sm:grid-cols-2" aria-label="Доступные игровые коллекции">
          <li v-for="deck in availableCollections" :key="deck.id">
            <button
              type="button"
              class="flex min-h-11 w-full items-center gap-2.5 rounded-control border-2 border-divider bg-surface px-3 py-2.5 text-left text-sm font-semibold transition-all duration-150 hover:-translate-y-0.5 hover:border-teal-400 hover:bg-teal-50 hover:shadow-retro-sm focus-visible:outline focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-focus disabled:pointer-events-none disabled:opacity-50"
              :disabled="pending || categoryLoading"
              @click="emit('addCollection', deck.id)"
            >
              <span class="grid h-8 w-8 shrink-0 place-items-center rounded-lg bg-raised text-teal-700" aria-hidden="true"><AppIcon name="plus" :size="14" /></span>
              <span class="min-w-0 flex-1 break-words">{{ deck.title }}</span>
              <StatusBadge :tone="deck.type === 'JEOPARDY' ? 'terracotta' : 'teal'">{{ deck.type === 'JEOPARDY' ? 'Своя игра' : 'Викторина' }}</StatusBadge>
            </button>
          </li>
        </ul>
      </div>
    </div>

    <div class="mt-3 grid gap-3 sm:grid-cols-2">
      <button type="button" class="group flex min-h-16 items-center gap-3 rounded-control border-2 border-divider bg-surface p-4 text-left transition-all duration-150 hover:-translate-y-0.5 hover:border-orange-400 hover:bg-orange-50 hover:shadow-retro focus-visible:outline focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-focus disabled:pointer-events-none disabled:opacity-50" :disabled="pending || stageDirty" @click="emit('addMarket')">
        <span class="grid h-10 w-10 shrink-0 place-items-center rounded-xl border-2 border-orange-200 bg-orange-50 text-orange-700 transition-transform group-hover:rotate-6" aria-hidden="true"><AppIcon name="chart" :size="18" /></span>
        <span class="min-w-0"><span class="block font-bold">Рынок прогнозов</span></span>
      </button>
      <button type="button" class="group flex min-h-16 items-center gap-3 rounded-control border-2 border-divider bg-surface p-4 text-left transition-all duration-150 hover:-translate-y-0.5 hover:border-teal-400 hover:bg-teal-50 hover:shadow-retro focus-visible:outline focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-focus disabled:pointer-events-none disabled:opacity-50" :disabled="pending || stageDirty" @click="emit('addAuction')">
        <span class="grid h-10 w-10 shrink-0 place-items-center rounded-xl border-2 border-navy-200 bg-navy-50 text-navy-700 transition-transform group-hover:-rotate-6" aria-hidden="true"><AppIcon name="coins" :size="18" /></span>
        <span class="min-w-0"><span class="block font-bold">Аукцион</span></span>
      </button>
      <button type="button" class="group flex min-h-16 items-center gap-3 rounded-control border-2 border-divider bg-surface p-4 text-left transition-all duration-150 hover:-translate-y-0.5 hover:border-sage-500 hover:bg-sage-50 hover:shadow-retro focus-visible:outline focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-focus disabled:pointer-events-none disabled:opacity-50" :disabled="pending || stageDirty" @click="emit('addRoulette')">
        <span class="grid h-10 w-10 shrink-0 place-items-center rounded-xl border-2 border-sage-300 bg-sage-50 text-sage-800 transition-transform group-hover:rotate-6" aria-hidden="true"><AppIcon name="sync" :size="18" /></span>
        <span class="min-w-0"><span class="block font-bold">Рулетка</span></span>
      </button>
      <button type="button" class="group flex min-h-16 items-center gap-3 rounded-control border-2 border-divider bg-surface p-4 text-left transition-all duration-150 hover:-translate-y-0.5 hover:border-terracotta-400 hover:bg-terracotta-50 hover:shadow-retro focus-visible:outline focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-focus disabled:pointer-events-none disabled:opacity-50" :disabled="pending || stageDirty" @click="emit('addCase')">
        <span class="grid h-10 w-10 shrink-0 place-items-center rounded-xl border-2 border-terracotta-200 bg-terracotta-50 text-terracotta-700 transition-transform group-hover:-rotate-6" aria-hidden="true"><AppIcon name="help" :size="18" /></span>
        <span class="min-w-0"><span class="block font-bold">Кейс</span></span>
      </button>
    </div>
  </section>
</template>
