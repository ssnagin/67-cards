<script setup lang="ts">
import BlocksView from '~/components/content/BlocksView.vue'
import NumberInput from '~/components/ui/NumberInput.vue'
import { cardToDoc, splitDoc } from '~/utils/content/richText'
import type { Card, ContentBlock } from '~/types/content/card'
import type { Deck } from '~/types/content/deck'
import type { GameStage } from '~/types/content/game'

type JeopardyCategory = NonNullable<NonNullable<GameStage['jeopardy']>['categories']>[number]

const props = defineProps<{
  categories: JeopardyCategory[]
  collections: Deck[]
  collectionsById: ReadonlyMap<string, Deck>
  collectionsError: string
  categoryCards: Record<string, Card[]>
  categoryCardErrors: Record<string, boolean>
  categoryLoading: boolean
  loadingCollections: boolean
}>()
const emit = defineEmits<{
  loadCollections: []
  move: [index: number, direction: number]
  add: []
  openPicker: []
  choose: [deckId: string]
  remove: [index: number]
}>()
const categoryDeck = defineModel<string>('categoryDeck', { required: true })
const categoryPickerOpen = defineModel<boolean>('categoryPickerOpen', { required: true })
const categorySearch = defineModel<string>('categorySearch', { required: true })

const matchedCategoryDecks = computed(() => {
  const query = categorySearch.value.trim().toLocaleLowerCase('ru')
  return props.collections.filter(deck => deck.type === 'JEOPARDY' && deck.title.toLocaleLowerCase('ru').includes(query)).slice(0, 50)
})

function categoryQuestion(deckId: string, cardId: string): ContentBlock[] | null {
  const card = props.categoryCards[deckId]?.find(item => item.id === cardId)
  if (!card) return null
  // Ambiguous legacy dividers can contain the answer in front; do not render them as a question.
  const front = card.front?.blocks ?? []
  if (front.some(block => block.type === 'text' && /->|→|\u2063/.test(block.content ?? ''))) return null
  try { return [{ type: 'richText', data: { doc: splitDoc(cardToDoc(card)).question } }] }
  catch { return null }
}
</script>

<template>
  <div class="rounded-control border-2 border-orange-300 bg-orange-50 p-3 text-sm text-orange-800">
    Это прежний формат поля. Добавьте коллекцию «Своя игра», чтобы управлять категориями в редакторе карточек.
  </div>
  <p v-if="collectionsError" class="text-sm font-semibold text-danger" role="alert">{{ collectionsError }} <button type="button" class="underline" @click="emit('loadCollections')">Повторить</button></p>
  <div v-for="(category, categoryIndex) in categories" :key="category.id" class="space-y-3 rounded-control border border-divider bg-surface p-4">
    <label class="block text-sm font-semibold">Название категории<UInput v-model="category.title" maxlength="200" required class="settings-input" /></label>
    <p class="text-sm text-muted">Коллекция: {{ collectionsById.get(category.deckId)?.title ?? category.deckId }}</p>
    <div v-for="price in category.prices" :key="price.cardId" class="space-y-2 rounded-control border border-divider bg-canvas p-3">
      <BlocksView v-if="categoryQuestion(category.deckId, price.cardId)" :blocks="categoryQuestion(category.deckId, price.cardId)!" />
      <p v-else class="text-sm text-muted">{{ categoryCardErrors[category.deckId] ? 'Коллекция недоступна.' : categoryCards[category.deckId] ? 'Вопрос недоступен для предпросмотра.' : 'Загружаем вопрос…' }} Идентификатор: {{ price.cardId }}</p>
      <label class="block max-w-xs text-sm font-semibold">Стоимость вопроса<NumberInput v-model.number="price.points" min="1" max="1000000" required class="settings-input" /></label>
    </div>
    <div class="flex flex-wrap gap-2">
      <button type="button" class="btn-ghost !min-h-9 !px-2.5 !py-1.5 !text-xs" :disabled="categoryIndex === 0" @click="emit('move', categoryIndex, -1)">Выше</button>
      <button type="button" class="btn-ghost !min-h-9 !px-2.5 !py-1.5 !text-xs" :disabled="categoryIndex === categories.length - 1" @click="emit('move', categoryIndex, 1)">Ниже</button>
      <button type="button" class="btn-ghost !min-h-9 !px-2.5 !py-1.5 !text-xs !text-danger" @click="emit('remove', categoryIndex)">Убрать категорию</button>
    </div>
  </div>
  <div class="flex flex-wrap items-center gap-2">
    <span class="text-sm font-semibold">Коллекция для новой категории:</span>
    <UButton type="button" variant="outline" :disabled="loadingCollections || categoryLoading" @click="emit('openPicker')">{{ collectionsById.get(categoryDeck)?.title ?? 'Найти коллекцию' }}</UButton>
    <button type="button" class="btn-secondary" :disabled="!categoryDeck || categoryLoading || !!collectionsError" @click="emit('add')">{{ categoryLoading ? 'Загружаем карточки…' : 'Добавить категорию' }}</button>
  </div>
  <UModal v-model="categoryPickerOpen">
    <div class="bg-surface p-5 text-content">
      <h2 class="heading-display text-xl">Выберите коллекцию</h2>
      <UInput v-model="categorySearch" autofocus class="mt-4" aria-label="Поиск коллекции" placeholder="Поиск по названию" />
      <p v-if="!matchedCategoryDecks.length" class="mt-4 text-muted">Коллекции не найдены.</p>
      <ul v-else class="mt-3 max-h-80 space-y-1 overflow-y-auto">
        <li v-for="deck in matchedCategoryDecks" :key="deck.id">
          <button type="button" class="btn-ghost w-full !justify-start" @click="emit('choose', deck.id)">{{ deck.title }}</button>
        </li>
      </ul>
      <p v-if="matchedCategoryDecks.length === 50" class="mt-3 text-sm text-muted">Показаны первые 50 результатов. Уточните поиск.</p>
    </div>
  </UModal>
</template>
