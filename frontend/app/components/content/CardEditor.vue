<script setup lang="ts">
import RichTextEditor from '~/components/content/RichTextEditor.vue'
import { useCardDraft } from '~/composables/content/useCardDraft'
import { cardToDoc, cardContentFromDoc } from '~/utils/content/richText'
import type { Card } from '~/types/content/card'
import type { JSONContent } from '@tiptap/core'

// Одна карточка = один Tiptap-документ (вопрос + разделитель + ответ).
// Автосохранение — через useCardDraft (debounce + очередь без гонки).
const props = defineProps<{ card: Card; persist: (card: Card) => Promise<Card> }>()

const { draft, dirty, error, saving, edit, dispose, flush } = useCardDraft(props.card, props.persist)

// Единый документ карточки (ProseMirror JSON). get — из richText-блока или лениво из legacy;
// set — заворачивает doc в richText-блок (front) и помечает черновик грязным.
const doc = computed<JSONContent>({
  get: () => cardToDoc(draft.value),
  set: (value: JSONContent) => {
    const { front, back } = cardContentFromDoc(value)
    draft.value = { ...draft.value, front, back }
    edit()
  },
})

onBeforeUnmount(() => dispose())

// Страница вызывает flush перед переключением активной карточки или удалением.
defineExpose({ flush, isDirty: () => dirty.value })
</script>

<template>
  <!-- Активная карточка: редактирование «как в Notion» — только подсвеченная рамка. -->
  <article class="relative -mx-2 rounded-control border border-focus/60 bg-surface/30 px-2 py-3">
    <span class="absolute right-2 top-3 text-xs font-medium" :class="error ? 'text-danger' : saving ? 'text-warning' : dirty ? 'text-warning' : 'text-muted'">
      {{ error || (saving ? 'Сохраняем…' : dirty ? 'Не сохранено' : 'Сохранено') }}
    </span>

    <RichTextEditor v-model="doc" placeholder="Введите текст… (нажмите / для вставки блока)" />
  </article>
</template>
