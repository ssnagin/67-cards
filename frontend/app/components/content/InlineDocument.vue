<script setup lang="ts">
import AppIcon from '~/components/base/AppIcon.vue'
import CardTableEditor from '~/components/content/CardTableEditor.vue'
import type { Card } from '~/types/content/card'
const props = defineProps<{ cards: Card[]; editable: boolean; canClear: boolean; editingId?: string; editingSide?: 'front' | 'back'; editingIndex?: number; rows: string[][]; busy: boolean; error: string }>()
const emit = defineEmits<{ edit: [id: string, side: 'front' | 'back']; table: [id: string, side: 'front' | 'back', index: number]; add: [afterId?: string]; 'update:rows': [rows: string[][]]; save: []; cancel: []; clear: [] }>()
const container = ref<HTMLElement | null>(null)
function documentKeys(event: KeyboardEvent) {
  if (!props.canClear || props.editingId || !container.value) return
  const selection = window.getSelection()
  if (!selection) return
  if ((event.ctrlKey || event.metaKey) && event.key.toLowerCase() === 'a') {
    const range = document.createRange()
    range.selectNodeContents(container.value)
    selection.removeAllRanges(); selection.addRange(range)
    event.preventDefault()
  } else if ((event.key === 'Backspace' || event.key === 'Delete') && selection.rangeCount) {
    const range = selection.getRangeAt(0)
    const all = document.createRange()
    all.selectNodeContents(container.value)
    if (range.compareBoundaryPoints(Range.START_TO_START, all) === 0 && range.compareBoundaryPoints(Range.END_TO_END, all) === 0) {
      event.preventDefault()
      emit('clear')
    }
  }
}
const ordered = computed(() => [...props.cards].sort((a, b) => (a.position ?? Number.MAX_SAFE_INTEGER) - (b.position ?? Number.MAX_SAFE_INTEGER)))
function activate(id: string, side: 'front' | 'back', index?: number) {
  if (!props.editable || props.editingId || !window.getSelection()?.isCollapsed) return
  if (index === undefined) emit('edit', id, side)
  else emit('table', id, side, index)
}
function parseRows(data: unknown): string[][] | null {
  if (!data || typeof data !== 'object' || !('rows' in data) || !Array.isArray(data.rows)) return null
  return data.rows.every(row => Array.isArray(row) && row.every(cell => typeof cell === 'string')) ? data.rows as string[][] : null
}
</script>
<template>
  <div ref="container" class="space-y-2" aria-label="Содержимое коллекции" :tabindex="canClear ? 0 : undefined" @keydown="documentKeys">
    <article
      v-for="card in ordered"
      :key="card.id"
      class="group relative rounded-control border border-divider bg-surface p-4 transition-colors hover:border-focus/60"
      :style="{ marginLeft: `${Math.min(card.depth ?? 0, 12) * 20}px` }"
    >
      <!-- Инлайн-кнопка «+»: добавить карточку после этой (появляется на hover) -->
      <button
        v-if="editable && !editingId"
        type="button"
        class="absolute -bottom-3 left-3 z-10 grid h-6 w-6 place-items-center rounded-full border border-divider bg-raised text-muted opacity-0 transition-opacity hover:bg-brand-primary hover:text-content group-hover:opacity-100 focus-visible:opacity-100 focus-visible:outline focus-visible:outline-2 focus-visible:outline-focus"
        :aria-label="`Добавить карточку после «${card.front?.blocks?.[0]?.content ?? ''}»`"
        title="Добавить карточку после этой"
        @mousedown.prevent
        @click="emit('add', card.id)"
      >
        <AppIcon name="plus" :size="14" />
      </button>

      <div v-for="side in (['front', 'back'] as const)" :key="side" :class="side === 'back' ? 'ml-6' : ''">
        <template v-if="side === 'front' || (card.back?.blocks ?? []).length">
          <div class="flex min-w-0 items-start gap-3 py-1">
            <span aria-hidden="true" class="mt-1 text-link">•</span>
            <div class="min-w-0 flex-1">
              <template v-for="(block, index) in (card[side]?.blocks ?? [])" :key="index">
                <p v-if="block?.type === 'text'" class="whitespace-pre-wrap break-words focus-visible:outline focus-visible:outline-2 focus-visible:outline-focus" :tabindex="editable && !editingId ? 0 : undefined" @click="activate(card.id, side)" @keydown.enter.prevent="activate(card.id, side)">{{ block.content }}</p>
                <div v-else-if="block?.type === 'table' && parseRows(block.data)" class="my-2 overflow-x-auto">
                  <template v-if="editingId === card.id && editingSide === side && editingIndex === index"><CardTableEditor :model-value="props.rows" :disabled="busy" @update:model-value="emit('update:rows', $event)" /><p v-if="error" class="text-danger" role="alert">{{ error }}</p><div class="flex gap-3"><button type="button" :disabled="busy" class="min-h-11 text-link underline" @click="emit('save')">Сохранить таблицу</button><button type="button" :disabled="busy" class="min-h-11 text-muted" @click="emit('cancel')">Отмена</button></div></template>
                  <template v-else><table class="border-collapse focus-visible:outline focus-visible:outline-2 focus-visible:outline-focus" :tabindex="editable && !editingId ? 0 : undefined" @click="activate(card.id, side, index)" @keydown.enter.prevent="activate(card.id, side, index)"><tbody><tr v-for="(row, ri) in parseRows(block.data)" :key="ri"><td v-for="(cell, ci) in row" :key="ci" class="min-w-20 border border-divider px-3 py-2 whitespace-pre-wrap">{{ cell }}</td></tr></tbody></table></template>
                </div>
                <img v-else-if="block?.type === 'image' && block.url" :src="block.url" alt="Изображение карточки" class="max-w-full">
                <p v-else-if="block?.type === 'image'" class="text-muted">Изображение недоступно</p>
                <p v-else-if="block?.type === 'table'" class="text-muted">Формат таблицы не поддерживается</p>
                <p v-else-if="block" class="text-muted">Содержимое этого типа недоступно для просмотра</p>
              </template>
              <template v-if="editingId === card.id && editingSide === side && editingIndex === -1"><CardTableEditor :model-value="props.rows" :disabled="busy" @update:model-value="emit('update:rows', $event)" /><p v-if="error" class="text-danger" role="alert">{{ error }}</p><div class="flex gap-3"><button type="button" :disabled="busy" class="min-h-11 text-link underline" @click="emit('save')">Сохранить таблицу</button><button type="button" :disabled="busy" class="min-h-11 text-muted" @click="emit('cancel')">Отмена</button></div></template>

            </div>
          </div>
        </template>
      </div>
    </article>

    <!-- Кнопка «Добавить карточку» внизу списка -->
    <button
      v-if="editable && !editingId"
      type="button"
      class="flex min-h-11 w-full items-center justify-center gap-2 rounded-control border border-dashed border-divider text-muted hover:border-focus hover:text-content focus-visible:outline focus-visible:outline-2 focus-visible:outline-focus"
      @mousedown.prevent
      @click="emit('add')"
    >
      <AppIcon name="plus" :size="16" />
      Добавить карточку
    </button>
  </div>
</template>
