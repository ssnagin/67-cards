<script setup lang="ts">
import BlocksView from '~/components/content/BlocksView.vue'
import type { Card } from '~/types/content/card'

const props = defineProps<{ cards: Card[] }>()
const emit = defineEmits<{ close: [] }>()
const index = ref(0)
const revealed = ref(false)
const completed = ref<Set<string>>(new Set())
const current = computed(() => props.cards[index.value])
const progress = computed(() => completed.value.size)
function reveal() {
  revealed.value = true
  if (current.value) completed.value = new Set([...completed.value, current.value.id])
}
function move(offset: number) {
  index.value = Math.max(0, Math.min(props.cards.length - 1, index.value + offset))
  revealed.value = false
}
</script>

<template>
  <section class="flex min-h-dvh flex-col px-6 py-5" aria-label="Тренировка карточек">
    <header class="flex justify-end"><button type="button" class="min-h-11 px-3 text-link focus-visible:outline focus-visible:outline-2 focus-visible:outline-focus" @click="emit('close')">Выйти из тренировки</button></header>
    <div class="mx-auto flex w-full max-w-3xl flex-1 flex-col justify-center gap-5 pb-12">
      <p v-if="!current" class="text-muted">В этой коллекции пока нет карточек.</p>
      <template v-else>
        <article class="space-y-5 bg-surface p-6 sm:p-10">
          <div v-for="(side, sideIndex) in [current.front, ...(revealed ? [current.back] : [])]" :key="sideIndex" :class="sideIndex ? 'border-t border-divider pt-5' : ''">
            <h2 class="mb-3 text-sm text-muted">{{ sideIndex ? 'Ответ' : 'Вопрос' }}</h2>
            <p v-if="!side?.blocks?.length" class="text-muted">Нет содержимого</p>
            <BlocksView v-else :blocks="side.blocks" />
          </div>
          <button v-if="!revealed" type="button" class="min-h-11 rounded-control bg-brand-primary px-4 font-semibold text-content" @click="reveal">Показать ответ</button>
        </article>
        <nav class="flex justify-between" aria-label="Карточки"><button type="button" :disabled="index === 0" class="min-h-11 px-4 text-link disabled:opacity-50" @click="move(-1)">Назад</button><button type="button" :disabled="index === cards.length - 1" class="min-h-11 px-4 text-link disabled:opacity-50" @click="move(1)">Далее</button></nav>
      </template>
    </div>
    <footer class="mx-auto w-full max-w-3xl pb-3"><label for="training-progress" class="mb-2 block text-sm text-muted">Карточка {{ cards.length ? index + 1 : 0 }} из {{ cards.length }} · Изучено {{ progress }}</label><progress id="training-progress" class="h-2 w-full accent-brand-primary" :value="progress" :max="Math.max(1, cards.length)" /></footer>
  </section>
</template>
