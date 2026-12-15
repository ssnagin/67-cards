<script setup lang="ts">
import RichTextEditor from '~/components/content/RichTextEditor.vue'
import MediaUpload from '~/components/content/MediaUpload.vue'
import MediaImage from '~/components/content/MediaImage.vue'
import { useCardDraft } from '~/composables/content/useCardDraft'
import { cardToDoc, cardContentFromDoc } from '~/utils/content/richText'
import type { Card } from '~/types/content/card'
import type { JSONContent } from '@tiptap/core'

// Одна карточка = один Tiptap-документ (вопрос + разделитель + ответ).
// Автосохранение — через useCardDraft (debounce + очередь без гонки).
const props = defineProps<{ card: Card; persist: (card: Card) => Promise<Card>; quiz: boolean; jeopardy?: boolean }>()

const emit = defineEmits<{ 'sync-status': [status: 'saved' | 'saving' | 'dirty' | 'error'] }>()
const imageDialog = ref<HTMLDialogElement | null>(null)
function openImageDialog() { imageDialog.value?.showModal() }

const { draft, dirty, error, saving, edit, dispose, flush } = useCardDraft(props.card, props.persist)

// Единый документ карточки (ProseMirror JSON). get — из richText-блока или лениво из legacy;
// set — заворачивает doc в richText-блок (front) и помечает черновик грязным.
const doc = computed<JSONContent>({
  get: () => cardToDoc(draft.value),
  set: (value: JSONContent) => {
    if (JSON.stringify(value) === JSON.stringify(cardToDoc(draft.value))) return
    const { front, back } = cardContentFromDoc(value)
    draft.value = { ...draft.value, front, back }
    edit()
  },
})

watch([dirty, saving, error], () => {
  emit('sync-status', error.value ? 'error' : saving.value ? 'saving' : dirty.value ? 'dirty' : 'saved')
}, { immediate: true })
function updateOption(index: number, value: string) {
  const options = [...(draft.value.quizOptions ?? ['', ''])]
  options[index] = value
  draft.value = { ...draft.value, quizOptions: options }
  edit()
}
function chooseOption(index: number) {
  draft.value = { ...draft.value, quizOptions: draft.value.quizOptions ?? ['', ''], correctOption: index }
  edit()
}
function removeOption(index: number) {
  const options = [...(draft.value.quizOptions ?? ['', ''])]
  options.splice(index, 1)
  const correct = draft.value.correctOption
  draft.value = { ...draft.value, quizOptions: options, correctOption: correct == null || correct === index ? null : correct > index ? correct - 1 : correct }
  edit()
}
function addOption() {
  draft.value = { ...draft.value, quizOptions: [...(draft.value.quizOptions ?? ['', '']), ''] }
  edit()
}
function updateImage(id: string | null) {
  draft.value = { ...draft.value, imageId: id }
  edit()
}
onBeforeUnmount(() => dispose())

// Страница вызывает flush перед переключением активной карточки или удалением.
defineExpose({ flush, isDirty: () => dirty.value })
</script>

<template>
  <!-- Активная карточка: редактирование «как в Notion» — только подсвеченная рамка. -->
  <article class="-mx-4 min-w-0 rounded-control border border-[color:color-mix(in_srgb,var(--color-focus)_60%,transparent)] bg-surface/30 px-4 py-4">
    <RichTextEditor v-model="doc" placeholder="Введите текст… (нажмите / для вставки блока)" @image="openImageDialog" />
    <button v-if="draft.imageId" type="button" class="block max-w-full rounded-control focus-visible:outline focus-visible:outline-2 focus-visible:outline-focus" aria-label="Изменить изображение ответа" @click="openImageDialog">
      <MediaImage :path="`/api/decks/${card.deckId}/images/${draft.imageId}`" alt="Изображение ответа" />
    </button>
    <Teleport to="body">
      <dialog ref="imageDialog" aria-labelledby="card-image-title" class="w-[calc(100%-2rem)] max-w-md rounded-control border border-divider bg-surface p-6 text-content shadow-lg backdrop:bg-black/60">
        <div class="flex items-center justify-between gap-4">
          <h2 id="card-image-title" class="text-lg font-semibold">Изображение ответа</h2>
          <button type="button" class="min-h-11 min-w-11 text-muted focus-visible:outline focus-visible:outline-2 focus-visible:outline-focus" aria-label="Закрыть" @click="imageDialog?.close()">×</button>
        </div>
        <MediaUpload :path="`/api/decks/${card.deckId}/images`" :image-id="draft.imageId" @update:image-id="updateImage" />
      </dialog>
    </Teleport>
    <fieldset v-if="quiz" class="mt-4 border-t border-divider pt-4">
      <legend class="text-sm font-semibold text-content">Варианты ответа</legend>
      <p class="mb-2 text-sm text-muted">{{ jeopardy ? 'Необязательно. Если используете варианты, отметьте правильный.' : 'Отметьте правильный вариант' }}</p>
      <div v-for="(option, index) in draft.quizOptions ?? ['', '']" :key="index" class="flex items-center gap-2">
        <input :id="`correct-${card.id}-${index}`" type="radio" :name="`correct-${card.id}`" :checked="draft.correctOption === index" :aria-label="`Правильный вариант ${index + 1}`" @change="chooseOption(index)">
        <input :value="option" :aria-label="`Вариант ответа ${index + 1}`" class="min-h-11 w-full bg-transparent px-2 text-content focus-visible:outline focus-visible:outline-2 focus-visible:outline-focus" @input="updateOption(index, ($event.target as HTMLInputElement).value)">
        <button type="button" class="min-h-11 px-2 text-muted hover:text-danger" :aria-label="`Удалить вариант ${index + 1}`" @click="removeOption(index)">×</button>
      </div>
      <button type="button" class="min-h-11 text-sm text-link" @click="addOption">Добавить вариант</button>
    </fieldset>

  </article>
</template>
