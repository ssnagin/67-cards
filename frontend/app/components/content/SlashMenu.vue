<script setup lang="ts">
import AppIcon from '~/components/base/AppIcon.vue'
import type { IconName } from '~/components/base/AppIcon.vue'

// Пункт slash-меню «/»: отображение (название + иконка). Выбор — через select(index),
// само выполнение команды делает SlashCommand (Suggestion), не этот компонент.
export interface SlashMenuItem {
  title: string
  icon: IconName
}

defineProps<{ items: SlashMenuItem[]; activeIndex: number; select: (index: number) => void }>()
</script>

<template>
  <div class="flex flex-col overflow-hidden rounded-control border border-divider bg-raised py-1 shadow-lg">
    <button
      v-for="(item, index) in items"
      :key="item.title"
      type="button"
      class="flex items-center gap-2.5 px-3 py-2 text-left text-[14px] text-content hover:bg-surface focus-visible:outline focus-visible:outline-2 focus-visible:outline-focus"
      :class="{ 'bg-surface': index === activeIndex }"
      @mousedown.prevent
      @click="select(index)"
    >
      <AppIcon :name="item.icon" :size="15" class="text-muted" />
      {{ item.title }}
    </button>
  </div>
</template>
