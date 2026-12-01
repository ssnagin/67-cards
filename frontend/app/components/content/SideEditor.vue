<script setup lang="ts">
import BlockEditor from '~/components/content/BlockEditor.vue'
import BlockInsertMenu from '~/components/content/BlockInsertMenu.vue'
import { makeBlock } from '~/utils/content/blocks'
import type { ContentBlock, ContentBlockType } from '~/types/content/card'

// Сторона карточки (вопрос/ответ) — набор блоков. Работает по v-model на ContentBlock[].
// `side` задаёт визуал: front (вопрос) крупнее/жирнее, back (ответ) — обычный.
const props = defineProps<{ modelValue: ContentBlock[]; side: 'front' | 'back'; disabled?: boolean }>()
const emit = defineEmits<{ 'update:modelValue': [blocks: ContentBlock[]] }>()

function insertBlock(type: ContentBlockType, afterIndex: number) {
  const next = [...props.modelValue]
  next.splice(afterIndex + 1, 0, makeBlock(type))
  emit('update:modelValue', next)
}

function setBlock(index: number, block: ContentBlock) {
  const next = [...props.modelValue]
  next[index] = block
  emit('update:modelValue', next)
}

function removeBlock(index: number) {
  emit('update:modelValue', props.modelValue.filter((_, i) => i !== index))
}
</script>

<template>
  <div>
    <div class="space-y-1">
      <BlockEditor
        v-for="(block, index) in modelValue"
        :key="index"
        :model-value="block"
        :side="side"
        :disabled="disabled"
        :show-insert="!disabled"
        @update:model-value="setBlock(index, $event)"
        @remove="removeBlock(index)"
        @insert="insertBlock($event, index)"
      />

      <!-- Пустая сторона или вставка в самый низ: «+» слева. -->
      <div v-if="!disabled && modelValue.length === 0" class="flex items-start gap-1 px-1">
        <BlockInsertMenu @select="insertBlock($event, -1)" />
        <p class="py-1 text-sm text-muted">Нет содержимого</p>
      </div>
    </div>
  </div>
</template>
