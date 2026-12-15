<script setup lang="ts">
import RichTextEditor from '~/components/content/RichTextEditor.vue'
import MediaUpload from '~/components/content/MediaUpload.vue'
import MediaImage from '~/components/content/MediaImage.vue'
import { useCardDraft } from '~/composables/content/useCardDraft'
import { cardToDoc, cardContentFromDoc } from '~/utils/content/richText'
import type { Card } from '~/types/content/card'
import type { DeckCategory } from '~/utils/apiEndpoints'
import type { JSONContent } from '@tiptap/core'

// Одна карточка = один Tiptap-документ (вопрос + разделитель + ответ).
// Автосохранение — через useCardDraft (debounce + очередь без гонки).
const props = defineProps<{ card: Card; persist: (card: Card) => Promise<Card>; quiz: boolean; jeopardy?: boolean; categories?: DeckCategory[] }>()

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
function toggleCorrect(index: number, checked: boolean) {
  const selected = new Set(draft.value.correctOptions ?? (draft.value.correctOption == null ? [] : [draft.value.correctOption]))
  if (checked) selected.add(index); else selected.delete(index)
  const correctOptions = [...selected].sort((a, b) => a - b)
  draft.value = { ...draft.value, quizOptions: draft.value.quizOptions ?? ['', ''], correctOptions, correctOption: correctOptions[0] ?? null, answerRule: draft.value.answerRule ?? 'ANY' }
  edit()
}
function changeRule(rule: 'ANY' | 'ALL') { draft.value = { ...draft.value, answerRule: rule }; edit() }
function removeOption(index: number) {
  const options = [...(draft.value.quizOptions ?? ['', ''])]
  options.splice(index, 1)
  const selected = draft.value.correctOptions ?? (draft.value.correctOption == null ? [] : [draft.value.correctOption])
  const correctOptions = selected.filter(i => i !== index).map(i => i > index ? i - 1 : i)
  draft.value = { ...draft.value, quizOptions: options, correctOptions, correctOption: correctOptions[0] ?? null }
  edit()
}
function addOption() {
  draft.value = { ...draft.value, quizOptions: [...(draft.value.quizOptions ?? ['', '']), ''] }
  edit()
}
function changeCategory(id: string | null) { draft.value = { ...draft.value, categoryId: id || null }; edit() }
function changePoints(value: string | number) { const points = Number(value); draft.value = { ...draft.value, points }; edit() }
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
    <div v-if="jeopardy" class="mt-4 grid gap-3 sm:grid-cols-2"><label>Категория <USelectMenu :model-value="draft.categoryId ?? ''" :options="(categories ?? []).map(category => ({ label: category.title, value: category.id }))" value-attribute="value" searchable searchable-placeholder="Поиск категории" placeholder="Выберите категорию" @update:model-value="changeCategory" /></label><label>Стоимость вопроса <UInput :model-value="draft.points ?? 100" type="number" min="1" max="1000000" @update:model-value="changePoints" /></label></div>
    <fieldset v-if="quiz && !jeopardy" class="mt-4 border-t border-divider pt-4">
      <legend class="text-sm font-semibold text-content">Варианты ответа</legend>
      <p class="mb-2 text-sm text-muted">{{ jeopardy ? 'Необязательно. Отметьте все правильные варианты.' : 'Отметьте все правильные варианты.' }}</p>
      <div v-for="(option, index) in draft.quizOptions ?? ['', '']" :key="index" class="flex items-center gap-2">
        <UCheckbox :id="`correct-${card.id}-${index}`" :model-value="(draft.correctOptions ?? (draft.correctOption == null ? [] : [draft.correctOption])).includes(index)" :aria-label="`Правильный вариант ${index + 1}`" @update:model-value="toggleCorrect(index, $event)" />
        <UInput :model-value="option" :aria-label="`Вариант ответа ${index + 1}`" class="w-full" size="lg" @update:model-value="updateOption(index, $event)" />
        <UButton type="button" color="red" variant="ghost" :aria-label="`Удалить вариант ${index + 1}`" @click="removeOption(index)">Удалить</UButton>
      </div>
      <UButton type="button" variant="ghost" @click="addOption">Добавить вариант</UButton>
      <label class="mt-3 block text-sm">Правило проверки <USelect :model-value="draft.answerRule ?? 'ANY'" :options="[{ label: 'Достаточно одного правильного', value: 'ANY' }, { label: 'Нужно выбрать все правильные', value: 'ALL' }]" @update:model-value="changeRule" /></label>
    </fieldset>

  </article>
</template>
