<script setup lang="ts">
import CardEditor from '~/components/content/CardEditor.vue'
import BlocksView from '~/components/content/BlocksView.vue'
import AppIcon from '~/components/base/AppIcon.vue'
import type { Card } from '~/types/content/card'

// Одна карточка в списке: либо редактор (активная), либо read-only.
// Функциональный ref на CardEditor вынесен сюда, а не в keyed v-for родителя,
// где v-if/v-else между компонентом и элементом ломал сопоставление узлов Vue.
interface EditorHandle { flush: () => Promise<boolean>; isDirty: () => boolean }

const props = defineProps<{
  card: Card
  quiz: boolean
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
  'drag-start': [id: string, event: DragEvent]
  'drag-over': [id: string, event: DragEvent]
  drop: [id: string, event: DragEvent]
  'drag-end': []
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
  <CardEditor v-if="isActive && !isReadOnly" :ref="setEditorRef" :card="card" :persist="persist" :quiz="quiz" @sync-status="emit('sync-status', $event)" />
  <!-- Read-only карточка: «сплошняк» как блок заметки в Notion — без рамки и фона,
       подсветка появляется только при наведении. Клик — перейти в редактирование. -->
  <article
    v-else
    class="group relative -mx-4 min-w-0 rounded-control border border-transparent px-4 py-4 transition-colors"
    :class="isReadOnly ? 'opacity-90' : 'cursor-text hover:bg-surface/50'"
    :role="isReadOnly ? undefined : 'button'"
    :tabindex="isReadOnly ? undefined : 0"
    @click="!isReadOnly && emit('activate', card.id)"
    @keydown.enter.prevent="!isReadOnly && emit('activate', card.id)"
    @keydown.space.prevent="!isReadOnly && emit('activate', card.id)"
  >
    <span v-if="isReadOnly" class="absolute right-2 top-3 text-xs text-muted" title="Эта карточка содержит данные, которые нельзя редактировать">Только просмотр</span>

    <!-- Drag-handle карточки (появляется при наведении) -->
    <button
      v-if="!isReadOnly"
      type="button"
      draggable="true"
      class="absolute -left-6 top-3 grid h-6 w-6 place-items-center rounded-control text-muted opacity-0 cursor-grab active:cursor-grabbing hover:text-content focus-visible:opacity-100 group-hover:opacity-100"
      aria-label="Перетащить карточку"
      title="Перетащить карточку"
      @dragstart="emit('drag-start', card.id, $event)"
      @dragend="emit('drag-end')"
      @mousedown.stop
    >
      <AppIcon name="grip" :size="14" />
    </button>

    <div>
      <BlocksView :blocks="card.front?.blocks ?? []" />
      <!-- Legacy: ответ ещё лежит в back (до ленивой миграции в единый richText-документ). -->
      <template v-if="(card.back?.blocks ?? []).length">
        <hr class="card-side-divider">
        <BlocksView :blocks="card.back.blocks" />
      </template>
    </div>
    <ul v-if="quiz && card.quizOptions?.length" class="mt-3 space-y-1 text-sm text-muted">
      <li v-for="(option, index) in card.quizOptions" :key="index">{{ index === card.correctOption ? '✓ ' : '○ ' }}{{ option || 'Пустой вариант' }}</li>
    </ul>
    <button
      v-if="!isReadOnly"
      type="button"
      class="absolute -right-1 -top-1 grid h-6 w-6 place-items-center rounded-full border border-divider bg-raised text-muted opacity-0 hover:text-danger focus-visible:opacity-100 focus-visible:outline focus-visible:outline-2 focus-visible:outline-focus group-hover:opacity-100"
      :aria-label="'Удалить карточку'"
      @click.stop="emit('remove', card.id)"
    >
      <AppIcon name="trash" :size="12" />
    </button>
  </article>
</template>
