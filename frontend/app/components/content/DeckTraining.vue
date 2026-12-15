<script setup lang="ts">
import MediaImage from '~/components/content/MediaImage.vue'
import { cardToDoc, splitDoc } from '~/utils/content/richText'
import { renderDoc } from '~/utils/content/renderDoc'
import type { Card } from '~/types/content/card'

const props = defineProps<{ cards: Card[]; quiz?: boolean }>()
const emit = defineEmits<{ close: [] }>()
const index = ref(0)
const revealed = ref(false)
const selectedOption = ref<number | null>(null)
const selectedOptions = ref<number[]>([])
const correctOptions = computed(() => current.value?.correctOptions ?? (current.value?.correctOption == null ? [] : [current.value.correctOption]))
const correctAnswer = computed(() => current.value?.answerRule === 'ALL' ? JSON.stringify([...selectedOptions.value].sort()) === JSON.stringify([...correctOptions.value].sort()) : selectedOption.value !== null && correctOptions.value.includes(selectedOption.value))
const completed = ref<Set<string>>(new Set())
const current = computed(() => props.cards[index.value])
const progress = computed(() => completed.value.size)
const quizOptions = computed(() => (current.value?.quizOptions ?? [])
  .map((text, index) => ({ text, index }))
  .filter(option => option.text.trim()))
const quizReady = computed(() => quizOptions.value.length >= 2
  && quizOptions.value.some(option => correctOptions.value.includes(option.index)))

function answer(option: number) {
  if (!quizReady.value || selectedOption.value !== null) return
  if (current.value?.answerRule === 'ALL') { selectedOptions.value = selectedOptions.value.includes(option) ? selectedOptions.value.filter(i => i !== option) : [...selectedOptions.value, option]; return }
  selectedOption.value = option
  reveal()
}

// Вопрос и ответ текущей карточки: единый richText-документ разрезается по разделителю.
const parts = computed(() => {
  if (!current.value) return null
  return splitDoc(cardToDoc(current.value))
})
const questionHtml = computed(() => renderDoc(parts.value?.question))
const answerHtml = computed(() => renderDoc(parts.value?.answer))

function reveal() {
  revealed.value = true
  if (current.value) completed.value = new Set([...completed.value, current.value.id])
}
function move(offset: number) {
  index.value = Math.max(0, Math.min(props.cards.length - 1, index.value + offset))
  revealed.value = false
  selectedOption.value = null
  selectedOptions.value = []
}
</script>

<template>
  <section class="flex min-h-dvh flex-col px-6 py-5" :aria-label="quiz ? 'Предпросмотр викторины' : 'Тренировка карточек'">
    <header class="flex justify-end"><button type="button" class="min-h-11 px-3 text-link focus-visible:outline focus-visible:outline-2 focus-visible:outline-focus" @click="emit('close')">{{ quiz ? 'Закрыть предпросмотр' : 'Выйти из тренировки' }}</button></header>
    <div class="mx-auto flex w-full max-w-3xl flex-1 flex-col justify-center gap-5 pb-12">
      <p v-if="!current" class="text-muted">В этой коллекции пока нет карточек.</p>
      <template v-else>
        <article class="space-y-5 bg-surface p-6 sm:p-10">
          <div>
            <h2 class="mb-3 text-sm text-muted">Вопрос</h2>
            <!-- eslint-disable-next-line vue/no-v-html -->
            <div class="rich-render" v-html="questionHtml" />
          </div>
          <template v-if="quiz">
            <ul v-if="quizReady" class="space-y-2" aria-label="Варианты ответа">
              <li v-for="option in quizOptions" :key="option.index">
                <button
                  type="button"
                  :disabled="revealed"
                  class="min-h-11 w-full rounded-control border border-divider px-4 py-2 text-left break-words hover:enabled:bg-raised focus-visible:outline focus-visible:outline-2 focus-visible:outline-focus"
                  @click="answer(option.index)"
                >
                  {{ option.text }}
                  <span v-if="revealed && correctOptions.includes(option.index)" class="ml-2 text-link">✓ Правильный ответ</span>
                  <span v-else-if="option.index === selectedOption || selectedOptions.includes(option.index)" class="ml-2 text-danger">✕ Ваш ответ</span>
                </button>
              </li>
            </ul>
            <UButton v-if="quizReady && current.answerRule === 'ALL' && !revealed" class="mt-3" :disabled="!selectedOptions.length" @click="reveal">Проверить ответ</UButton>
            <p v-if="!quizReady" class="text-muted">Для проверки ответа заполните хотя бы два варианта и отметьте правильный.</p>
            <p v-if="revealed" role="status">{{ correctAnswer ? 'Верно!' : 'Неверно.' }}</p>
          </template>
          <div v-if="revealed && !quiz" class="border-t border-divider pt-5">
            <h2 class="mb-3 text-sm text-muted">Ответ</h2>
            <!-- eslint-disable-next-line vue/no-v-html -->
            <div class="rich-render" v-html="answerHtml" />
          </div>
          <MediaImage v-if="revealed && current.imageId" :path="`/api/decks/${current.deckId}/images/${current.imageId}`" alt="Изображение ответа" />
          <button v-if="!quiz && !revealed" type="button" class="min-h-11 rounded-control bg-brand-primary px-4 font-semibold text-content" @click="reveal">Показать ответ</button>
        </article>
        <nav class="flex justify-between" aria-label="Карточки"><button type="button" :disabled="index === 0" class="min-h-11 px-4 text-link disabled:opacity-50" @click="move(-1)">Назад</button><button type="button" :disabled="index === cards.length - 1" class="min-h-11 px-4 text-link disabled:opacity-50" @click="move(1)">Далее</button></nav>
      </template>
    </div>
    <footer class="mx-auto w-full max-w-3xl pb-3"><label for="training-progress" class="mb-2 block text-sm text-muted">Карточка {{ cards.length ? index + 1 : 0 }} из {{ cards.length }} · Изучено {{ progress }}</label><progress id="training-progress" class="h-2 w-full accent-brand-primary" :value="progress" :max="Math.max(1, cards.length)" /></footer>
  </section>
</template>

<style scoped>
/* Рендер richText (генерируется из Tiptap) — базовые стили. */
.rich-render :deep(p) { margin: 0 0 0.25rem; }
.rich-render :deep(h1) { font-size: 1.5rem; font-weight: 700; margin: 0.5rem 0 0.25rem; }
.rich-render :deep(h2) { font-size: 1.25rem; font-weight: 700; margin: 0.5rem 0 0.25rem; }
.rich-render :deep(h3) { font-size: 1.125rem; font-weight: 600; margin: 0.5rem 0 0.25rem; }
.rich-render :deep(ul), .rich-render :deep(ol) { padding-left: 1.5rem; margin: 0 0 0.25rem; }
.rich-render :deep(ul) { list-style: disc; }
.rich-render :deep(ol) { list-style: decimal; }
.rich-render :deep(a) { color: var(--color-link); text-decoration: underline; }
.rich-render :deep(table) { border-collapse: collapse; width: 100%; margin: 0.5rem 0; }
.rich-render :deep(th), .rich-render :deep(td) { border: 1px solid var(--color-divider); padding: 0.375rem 0.75rem; text-align: left; }
.rich-render :deep(th) { background: var(--color-raised); font-weight: 600; }
</style>
