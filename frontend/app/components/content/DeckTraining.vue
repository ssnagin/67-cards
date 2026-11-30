<script setup lang="ts">
import type { Card, ContentBlock } from '~/types/content/card'

const props = defineProps<{ cards: Card[] }>()
const emit = defineEmits<{ close: [] }>()
const index = ref(0)
const revealed = ref(false)
const current = computed(() => props.cards[index.value])

// При изменении набора не оставляем указатель за его границами.
watch(() => props.cards, () => {
  index.value = Math.min(index.value, Math.max(0, props.cards.length - 1))
  revealed.value = false
})

function move(offset: number) {
  index.value = Math.max(0, Math.min(props.cards.length - 1, index.value + offset))
  revealed.value = false
}

// Неподдерживаемые данные остаются видимыми, а не теряются.
function tableRows(data: unknown): string[][] | null {
  if (!data || typeof data !== 'object' || !('rows' in data)) return null
  const rows = data.rows
  if (!Array.isArray(rows) || !rows.length || !rows.every(row => Array.isArray(row) && row.length > 0 && row.every(cell => typeof cell === 'string'))) return null
  if (!rows.every(row => row.length === rows[0].length)) return null
  return rows as string[][]
}

function structuredData(block: ContentBlock): string {
  if (block.data === undefined) return ''
  return typeof block.data === 'string' ? block.data : JSON.stringify(block.data, null, 2)
}
</script>

<template>
  <section aria-label="Тренировка карточек" class="mx-auto w-full max-w-3xl space-y-6">
    <header class="flex flex-wrap items-center justify-between gap-3">
      <h2 class="text-2xl font-semibold">Тренировка</h2>
      <button type="button" class="min-h-11 rounded-control px-3 font-semibold text-link focus-visible:outline focus-visible:outline-2 focus-visible:outline-focus" @click="emit('close')">Закрыть</button>
    </header>

    <p v-if="!current" class="border border-divider bg-surface p-6 text-muted">В этой коллекции пока нет карточек.</p>
    <template v-else>
      <p class="text-sm text-muted" aria-live="polite">Карточка {{ index + 1 }} из {{ cards.length }}</p>
      <article class="min-w-0 space-y-5 border border-divider bg-surface p-5 sm:p-8">
        <template v-for="(side, sideIndex) in [current.front, ...(revealed ? [current.back] : [])]" :key="sideIndex">
          <div :class="sideIndex ? 'border-t border-divider pt-5' : ''">
            <h3 class="mb-3 text-sm font-semibold text-muted">{{ sideIndex ? 'Ответ' : 'Вопрос' }}</h3>
            <p v-if="!side?.blocks?.length" class="text-muted">Нет содержимого</p>
            <div v-for="(block, blockIndex) in (side?.blocks ?? []).filter(Boolean)" :key="blockIndex" class="mb-3 min-w-0 last:mb-0">
              <p v-if="block.content != null" class="whitespace-pre-wrap break-words">{{ block.content }}</p>
              <img v-if="block.type === 'image' && block.url" :src="block.url" alt="Изображение карточки" class="mt-2 h-auto max-w-full">
              <p v-else-if="block.type === 'image' && block.fileId" class="break-all text-sm text-muted">Изображение: {{ block.fileId }}</p>
              <div v-if="block.type === 'table' && tableRows(block.data)" class="mt-2 overflow-x-auto" tabindex="0" aria-label="Таблица карточки">
                <table class="w-full border-collapse text-left">
                  <caption class="sr-only">Таблица карточки</caption>
                  <tbody>
                    <tr v-for="(row, rowIndex) in tableRows(block.data)" :key="rowIndex">
                      <td v-for="(cell, columnIndex) in row" :key="columnIndex" class="border border-divider p-2 whitespace-pre-wrap break-words">{{ cell }}</td>
                    </tr>
                  </tbody>
                </table>
              </div>
              <pre v-else-if="block.data != null" class="mt-2 overflow-x-auto whitespace-pre-wrap break-words text-sm">{{ structuredData(block) }}</pre>
            </div>
          </div>
        </template>
        <button v-if="!revealed" type="button" class="min-h-11 rounded-control bg-brand-primary px-4 font-semibold text-white hover:bg-brand-primary-hover focus-visible:outline focus-visible:outline-2 focus-visible:outline-focus" @click="revealed = true">Показать ответ</button>
      </article>
      <nav aria-label="Переход между карточками" class="flex justify-between gap-3">
        <button type="button" :disabled="index === 0" class="min-h-11 rounded-control bg-raised px-4 font-semibold focus-visible:outline focus-visible:outline-2 focus-visible:outline-focus disabled:opacity-50" @click="move(-1)">Назад</button>
        <button type="button" :disabled="index === cards.length - 1" class="min-h-11 rounded-control bg-raised px-4 font-semibold focus-visible:outline focus-visible:outline-2 focus-visible:outline-focus disabled:opacity-50" @click="move(1)">Далее</button>
      </nav>
    </template>
  </section>
</template>
