<script setup lang="ts">
// Иконка — это Font Awesome (webfont из @fortawesome/fontawesome-free).
// Мы не храним SVG-пути сами: только маппинг семантического имени на класс FA.
// Иконка наследует цвет через currentColor, размер — через font-size (свойство size).
type IconName =
  | 'cards' | 'chevron-down' | 'chevron-up' | 'clock' | 'arrow-right' | 'arrow-left' | 'sliders'
  | 'ellipsis-vertical' | 'image' | 'lock' | 'eye' | 'check' | 'logout' | 'user' | 'plus' | 'trash' | 'pen'
  | 'help' | 'table' | 'sync' | 'warning' | 'xmark' | 'list' | 'grip'

// fa-solid (filled) vs fa-regular (outline) — в соответствии с исходным набором FA Free.
const FA_CLASS: Record<IconName, string> = {
  cards: 'fa-solid fa-layer-group',
  'chevron-down': 'fa-solid fa-chevron-down',
  'chevron-up': 'fa-solid fa-chevron-up',
  clock: 'fa-regular fa-clock',
  'arrow-right': 'fa-solid fa-arrow-right',
  'arrow-left': 'fa-solid fa-arrow-left',
  sliders: 'fa-solid fa-sliders',
  'ellipsis-vertical': 'fa-solid fa-ellipsis-vertical',
  image: 'fa-regular fa-image',
  lock: 'fa-solid fa-lock',
  eye: 'fa-regular fa-eye',
  check: 'fa-solid fa-check',
  logout: 'fa-solid fa-arrow-right-from-bracket',
  user: 'fa-regular fa-user',
  plus: 'fa-solid fa-plus',
  trash: 'fa-regular fa-trash-can',
  pen: 'fa-solid fa-pen',
  help: 'fa-regular fa-circle-question',
  table: 'fa-solid fa-table',
  sync: 'fa-solid fa-arrows-rotate',
  warning: 'fa-solid fa-triangle-exclamation',
  xmark: 'fa-solid fa-xmark',
  list: 'fa-solid fa-list-ul',
  grip: 'fa-solid fa-grip-vertical',
}

const props = defineProps<{ name: IconName; size?: number }>()
const size = computed(() => props.size ?? 24)
</script>

<template>
  <i
    :class="FA_CLASS[name]"
    :style="{ fontSize: `${size}px`, width: `${size}px`, height: `${size}px`, lineHeight: `${size}px` }"
    aria-hidden="true"
  />
</template>
