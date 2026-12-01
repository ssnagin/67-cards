<script setup lang="ts">
import SideEditor from '~/components/content/SideEditor.vue'
import { useCardDraft } from '~/composables/content/useCardDraft'
import type { Card, CardSide } from '~/types/content/card'

// Одна карточка: «Вопрос» (front) и «Ответ» (back), каждый — набор блоков.
// Автосохранение — через useCardDraft (deep-копия + debounce + очередь без гонки).
const props = defineProps<{ card: Card; persist: (card: Card) => Promise<Card> }>()

const { draft, dirty, error, saving, edit, dispose, flush } = useCardDraft(props.card, props.persist)

function sideBlocks(side: 'front' | 'back'): { get: () => CardSide['blocks']; set: (blocks: CardSide['blocks']) => void } {
  return {
    get: () => draft.value[side].blocks,
    set: (blocks) => {
      draft.value[side] = { ...draft.value[side], blocks }
      edit()
    },
  }
}

const frontBlocks = computed(sideBlocks('front'))
const backBlocks = computed(sideBlocks('back'))

onBeforeUnmount(() => dispose())

// Страница вызывает flush перед переключением активной карточки или удалением,
// чтобы не потерять незафлашенные правки; isDirty — для beforeunload-предупреждения.
defineExpose({ flush, isDirty: () => dirty.value })
</script>

<template>
  <!-- Активная карточка: редактирование «как в Notion» — без сплошной коробки,
       только подсвеченная рамка вокруг редактируемой карточки. -->
  <article class="relative -mx-2 rounded-control border border-focus/60 bg-surface/30 px-2 py-3">
    <!-- статус сохранения -->
    <span class="absolute right-2 top-3 text-xs font-medium" :class="error ? 'text-danger' : saving ? 'text-warning' : dirty ? 'text-warning' : 'text-muted'">
      {{ error || (saving ? 'Сохраняем…' : dirty ? 'Не сохранено' : 'Сохранено') }}
    </span>

    <div class="space-y-3">
      <SideEditor v-model="frontBlocks" side="front" />
      <div class="h-px bg-divider" />
      <SideEditor v-model="backBlocks" side="back" />
    </div>
  </article>
</template>
