<script setup lang="ts">
import type { Card, ContentBlock } from '~/types/content/card'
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
function tableRows(data: unknown): string[][] | null {
  if (!data || typeof data !== 'object' || !('rows' in data) || !Array.isArray(data.rows)) return null
  return data.rows.every(row => Array.isArray(row) && row.every(cell => typeof cell === 'string')) ? data.rows as string[][] : null
}
function structuredData(block: ContentBlock) { return typeof block.data === 'string' ? block.data : JSON.stringify(block.data, null, 2) }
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
            <div v-for="(block, blockIndex) in (side?.blocks ?? []).filter(Boolean)" :key="blockIndex" class="mb-3">
              <p v-if="block.content != null" class="whitespace-pre-wrap break-words">{{ block.content }}</p>
              <img v-if="block.type === 'image' && block.url" :src="block.url" alt="Изображение карточки" class="max-w-full">
              <p v-else-if="block.type === 'image'" class="text-muted">Изображение недоступно</p>
              <div v-if="block.type === 'table' && tableRows(block.data)" class="overflow-x-auto" tabindex="0" aria-label="Таблица карточки"><table class="border-collapse"><tbody><tr v-for="(row, ri) in tableRows(block.data)" :key="ri"><td v-for="(cell, ci) in row" :key="ci" class="border border-divider px-3 py-2">{{ cell }}</td></tr></tbody></table></div>
              <pre v-else-if="block.data != null" class="overflow-x-auto whitespace-pre-wrap">{{ structuredData(block) }}</pre>
            </div>
          </div>
          <button v-if="!revealed" type="button" class="min-h-11 rounded-control bg-brand-primary px-4 font-semibold text-content" @click="reveal">Показать ответ</button>
        </article>
        <nav class="flex justify-between" aria-label="Карточки"><button type="button" :disabled="index === 0" class="min-h-11 px-4 text-link disabled:opacity-50" @click="move(-1)">Назад</button><button type="button" :disabled="index === cards.length - 1" class="min-h-11 px-4 text-link disabled:opacity-50" @click="move(1)">Далее</button></nav>
      </template>
    </div>
    <footer class="mx-auto w-full max-w-3xl pb-3"><label for="training-progress" class="mb-2 block text-sm text-muted">Карточка {{ cards.length ? index + 1 : 0 }} из {{ cards.length }} · Изучено {{ progress }}</label><progress id="training-progress" class="h-2 w-full accent-brand-primary" :value="progress" :max="Math.max(1, cards.length)" /></footer>
  </section>
</template>
