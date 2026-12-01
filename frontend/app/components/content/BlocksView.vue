<script setup lang="ts">
import { renderMarkdown } from '~/utils/markdown'
import type { ContentBlock } from '~/types/content/card'

// Read-only рендер набора блоков стороны карточки (вопрос или ответ).
// Каждый блок рендерится по типу: text (markdown), list, table, image; неизвестные — заглушка.
// `emphasis` — вопрос (front): крупнее и жирнее; ответ/прочее — обычный.
defineProps<{ blocks: ContentBlock[]; emphasis?: boolean }>()

function listItems(data: unknown): { items: string[]; ordered: boolean } | null {
  if (!data || typeof data !== 'object' || !('items' in data)) return null
  const items = (data as { items?: unknown }).items
  if (!Array.isArray(items) || !items.every(item => typeof item === 'string')) return null
  const ordered = (data as { ordered?: unknown }).ordered === true
  return { items: items as string[], ordered }
}

function tableRows(data: unknown): string[][] | null {
  if (!data || typeof data !== 'object' || !('rows' in data)) return null
  const rows = (data as { rows?: unknown }).rows
  if (!Array.isArray(rows)) return null
  if (!rows.every(row => Array.isArray(row) && row.every(cell => typeof cell === 'string'))) return null
  return rows as string[][]
}
</script>

<template>
  <div class="space-y-1">
    <template v-for="(block, index) in blocks" :key="index">
      <!-- text: markdown. v-html безопасен: результат renderMarkdown уже очищен DOMPurify. -->
      <!-- eslint-disable-next-line vue/no-v-html -->
      <div v-if="block?.type === 'text'" class="whitespace-pre-wrap break-words prose-content" :class="emphasis ? 'text-lg font-semibold' : ''" v-html="renderMarkdown(block.content ?? '')" />

      <!-- list -->
      <component
        :is="listItems(block?.data)?.ordered ? 'ol' : 'ul'"
        v-else-if="block?.type === 'list' && listItems(block?.data)"
        class="list-inside space-y-0.5"
        :class="emphasis ? 'text-lg font-semibold' : ''"
      >
        <!-- eslint-disable-next-line vue/no-v-html -->
        <li v-for="(item, itemIndex) in listItems(block!.data)!.items" :key="itemIndex" class="prose-content" v-html="renderMarkdown(item)" />
      </component>

      <!-- table -->
      <div v-else-if="block?.type === 'table' && tableRows(block?.data)" class="overflow-x-auto py-1">
        <table class="border-collapse text-left">
          <tbody>
            <tr v-for="(row, rowIndex) in tableRows(block!.data)!" :key="rowIndex">
              <td v-for="(cell, cellIndex) in row" :key="cellIndex" class="min-w-20 border border-divider px-3 py-2 whitespace-pre-wrap">{{ cell }}</td>
            </tr>
          </tbody>
        </table>
      </div>

      <!-- image -->
      <img v-else-if="block?.type === 'image' && block.url" :src="block.url" alt="Изображение карточки" class="max-w-full rounded-control">
      <p v-else-if="block?.type === 'image'" class="text-muted">Изображение скоро</p>

      <!-- unknown → read-only, данные не теряем -->
      <p v-else-if="block" class="text-muted">Содержимое этого типа недоступно для просмотра</p>
    </template>
  </div>
</template>

<style scoped>
/* Markdown-контент: ссылки и базовые отступы в теме проекта. */
.prose-content :deep(a) { color: var(--color-link); text-decoration: underline; }
.prose-content :deep(p) { margin: 0; }
.prose-content :deep(p + p) { margin-top: 0.25rem; }
</style>
