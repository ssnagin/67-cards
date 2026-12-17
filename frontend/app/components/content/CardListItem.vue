<script setup lang="ts">
import CardEditor from '~/components/content/CardEditor.vue'
import BlocksView from '~/components/content/BlocksView.vue'
import MediaImage from '~/components/content/MediaImage.vue'
import AppIcon from '~/components/base/AppIcon.vue'
import type { Card } from '~/types/content/card'
import type { DeckCategory } from '~/utils/apiEndpoints'

// Одна карточка в списке: либо редактор (активная), либо read-only.
// Функциональный ref на CardEditor вынесен сюда, а не в keyed v-for родителя,
// где v-if/v-else между компонентом и элементом ломал сопоставление узлов Vue.
interface EditorHandle { flush: () => Promise<boolean>; isDirty: () => boolean }

const props = defineProps<{
  card: Card
  quiz: boolean
  jeopardy?: boolean
  categories?: DeckCategory[]
  isActive: boolean
  isReadOnly: boolean
  persist: (card: Card) => Promise<Card>
  // Родитель ведёт Map<cardId, handle>, чтобы координировать flush активной карточки.
  register?: (id: string, handle: EditorHandle | null) => void
}>()
const emit = defineEmits<{
  'sync-status': [status: 'saved' | 'saving' | 'dirty' | 'error']
  activate: [id: string]
  remove: [id: string]
}>()

const editor = ref<EditorHandle | null>(null)

function setEditorRef(el: unknown) {
  editor.value = (el as EditorHandle) ?? null
}

// flush/isDirty — замыкания над `editor`, поэтому всегда читают текущий редактор,
// даже когда isActive переключает CardEditor туда-обратно.
function flush() {
  return editor.value?.flush() ?? Promise.resolve(true)
}
function isDirty() {
  return editor.value?.isDirty?.() ?? false
}

onMounted(() => props.register?.(props.card.id, { flush, isDirty }))
onBeforeUnmount(() => props.register?.(props.card.id, null))
</script>

<template>
  <CardEditor v-if="isActive && !isReadOnly" :ref="setEditorRef" :card="card" :persist="persist" :quiz="quiz" :jeopardy="jeopardy" :categories="categories" @sync-status="emit('sync-status', $event)" />
  <!-- Read-only карточка: «сплошняк» как блок заметки в Notion — без рамки и фона,
       подсветка появляется только при наведении. Клик — перейти в редактирование. -->
  <article
    v-else
    class="group relative -mx-4 min-w-0 rounded-card border-2 border-transparent px-4 py-4 transition-all duration-150"
    :class="isReadOnly ? '' : 'cursor-text hover:border-divider hover:bg-surface hover:shadow-retro-sm'"
    :role="isReadOnly ? undefined : 'button'"
    :tabindex="isReadOnly ? undefined : 0"
    @click="!isReadOnly && emit('activate', card.id)"
    @keydown.enter.prevent="!isReadOnly && emit('activate', card.id)"
    @keydown.space.prevent="!isReadOnly && emit('activate', card.id)"
  >
    <span v-if="isReadOnly" class="badge badge-navy absolute right-2 top-3" title="Эта карточка содержит данные, которые нельзя редактировать">Только просмотр</span>

    <p v-if="jeopardy" class="mb-2 flex flex-wrap items-center gap-2 text-sm text-muted">
      <span>{{ categories?.find(category => category.id === card.categoryId)?.title ?? 'Без категории' }}</span>
      <span class="badge badge-orange">{{ card.points ?? 100 }} баллов</span>
    </p>
    <div>
      <BlocksView :blocks="card.front?.blocks ?? []" />
      <MediaImage v-if="card.imageId" :path="`/api/decks/${card.deckId}/images/${card.imageId}`" alt="Изображение карточки" />
      <!-- Legacy: ответ ещё лежит в back (до ленивой миграции в единый richText-документ). -->
      <template v-if="(card.back?.blocks ?? []).length">
        <hr class="card-side-divider">
        <BlocksView :blocks="card.back.blocks" />
      </template>
    </div>
    <ul v-if="quiz && card.quizOptions?.length" class="mt-3 space-y-1 text-sm text-muted">
      <li v-for="(option, index) in card.quizOptions" :key="index">{{ (card.correctOptions ?? (card.correctOption == null ? [] : [card.correctOption])).includes(index) ? '✓ ' : '○ ' }}{{ option || 'Пустой вариант' }}</li>
    </ul>
    <button
      v-if="!isReadOnly"
      type="button"
      class="absolute -right-2 -top-2 grid h-8 w-8 place-items-center rounded-full border-2 border-divider bg-surface text-muted opacity-0 shadow-retro-sm transition-all duration-150 hover:border-danger hover:text-danger focus-visible:opacity-100 focus-visible:outline focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-focus group-hover:opacity-100 group-focus-within:opacity-100"
      :aria-label="'Удалить карточку'"
      @click.stop="emit('remove', card.id)"
    >
      <AppIcon name="trash" :size="13" />
    </button>
  </article>
</template>
