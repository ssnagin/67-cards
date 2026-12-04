<script setup lang="ts">
import AppIcon from '~/components/base/AppIcon.vue'
import type { IconName } from '~/components/base/AppIcon.vue'

// Пункт меню вставки блока: отображение (название + иконка). Выбор — через select(index).
// Поддержка клавиатуры: ArrowUp/Down двигают активный пункт, Enter — выбор (обрабатывается
// родителем через onKeyDown в SlashCommand, который вызывает expose-методы ниже).
export interface SlashMenuItem {
  title: string
  icon: IconName
}

const props = defineProps<{ items: SlashMenuItem[]; select: (index: number) => void }>()

const activeIndex = ref(0)

// При смене списка (фильтрация по запросу) сбрасываем активный пункт на первый.
watch(
  () => props.items,
  () => {
    if (activeIndex.value >= props.items.length) activeIndex.value = 0
  },
)

function move(delta: number) {
  const len = props.items.length
  if (!len) return
  activeIndex.value = (activeIndex.value + delta + len) % len
}

function chooseCurrent() {
  const item = props.items[activeIndex.value]
  if (item) props.select(activeIndex.value)
}

// Родитель (SlashCommand) управляет клавиатурой через эти методы.
defineExpose({ move, chooseCurrent })
</script>

<template>
  <div class="flex flex-col overflow-hidden rounded-control border border-divider bg-raised py-1 shadow-lg">
    <button
      v-for="(item, index) in props.items"
      :key="item.title"
      type="button"
      class="flex items-center gap-2.5 px-3 py-2 text-left text-[14px] text-content hover:bg-surface focus-visible:outline focus-visible:outline-2 focus-visible:outline-focus"
      :class="{ 'bg-surface': index === activeIndex }"
      @mousedown.prevent
      @mousemove="activeIndex = index"
      @click="props.select(index)"
    >
      <AppIcon :name="item.icon" :size="15" class="text-muted" />
      {{ item.title }}
    </button>
  </div>
</template>
