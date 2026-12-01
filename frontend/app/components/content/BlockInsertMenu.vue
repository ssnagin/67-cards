<script setup lang="ts">
import AppIcon from '~/components/base/AppIcon.vue'
import { INSERTABLE_BLOCK_TYPES } from '~/utils/content/blocks'
import type { ContentBlockType } from '~/types/content/card'

// Круглая кнопка «+» (размером со строку) и выпадающее меню вставки блока.
// Появляется слева от строки; выбор типа эмитит select(type).
const emit = defineEmits<{ select: [type: ContentBlockType] }>()

const open = ref(false)
const root = ref<HTMLElement | null>(null)

function toggle() {
  open.value = !open.value
}

function choose(type: ContentBlockType) {
  open.value = false
  emit('select', type)
}

// Закрытие по клику вне меню.
function onDocumentClick(event: MouseEvent) {
  if (root.value && !root.value.contains(event.target as Node)) open.value = false
}
function onDocumentKey(event: KeyboardEvent) {
  if (event.key === 'Escape') open.value = false
}
onMounted(() => {
  document.addEventListener('click', onDocumentClick)
  document.addEventListener('keydown', onDocumentKey)
})
onBeforeUnmount(() => {
  document.removeEventListener('click', onDocumentClick)
  document.removeEventListener('keydown', onDocumentKey)
})
</script>

<template>
  <div ref="root" class="relative">
    <button
      type="button"
      class="grid h-6 w-6 place-items-center rounded-full text-muted transition-colors hover:bg-raised hover:text-content"
      :aria-label="open ? 'Закрыть меню вставки блока' : 'Добавить блок'"
      :aria-expanded="open"
      @click.stop="toggle"
    >
      <AppIcon :name="open ? 'xmark' : 'plus'" :size="14" />
    </button>

    <div
      v-if="open"
      role="menu"
      class="absolute left-0 top-7 z-40 w-48 rounded-control border border-divider bg-raised py-1 shadow-lg"
    >
      <button
        v-for="bt in INSERTABLE_BLOCK_TYPES"
        :key="bt.type"
        type="button"
        role="menuitem"
        class="flex w-full items-center gap-2.5 px-3 py-2 text-left text-[14px] text-content hover:bg-surface focus-visible:outline focus-visible:outline-2 focus-visible:outline-focus"
        @click.stop="choose(bt.type)"
      >
        <AppIcon :name="bt.icon === 'text' ? 'pen' : bt.icon" :size="15" class="text-muted" />
        {{ bt.label }}
      </button>
    </div>
  </div>
</template>
