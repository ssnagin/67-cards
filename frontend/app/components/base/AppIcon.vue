<script setup lang="ts">
// Иконка — это Font Awesome (webfont из @fortawesome/fontawesome-free).
// Мы не храним SVG-пути сами: только маппинг семантического имени на класс FA.
// Иконка наследует цвет через currentColor, размер — через font-size (свойство size).
export type IconName =
  | 'cards' | 'chevron-down' | 'chevron-up' | 'clock' | 'arrow-right' | 'arrow-left' | 'sliders'
  | 'ellipsis-vertical' | 'image' | 'lock' | 'eye' | 'check' | 'logout' | 'user' | 'plus' | 'trash' | 'pen'
  | 'help' | 'table' | 'sync' | 'warning' | 'xmark' | 'list' | 'grip' | 'play'
  | 'settings' | 'heading' | 'paragraph' | 'list-ordered' | 'divider' | 'bold' | 'italic' | 'link' | 'strike'

// fa-solid (filled) vs fa-regular (outline) — в соответствии с исходным набором FA Free.
const FA_CLASS: Record<IconName, string> = {
  cards: 'fa-solid fa-layer-group',
  settings: 'fa-solid fa-gear',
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
  play: 'fa-solid fa-play',
  help: 'fa-regular fa-circle-question',
  table: 'fa-solid fa-table',
  sync: 'fa-solid fa-arrows-rotate',
  warning: 'fa-solid fa-triangle-exclamation',
  xmark: 'fa-solid fa-xmark',
  list: 'fa-solid fa-list-ul',
  grip: 'fa-solid fa-grip-vertical',
  heading: 'fa-solid fa-heading',
  paragraph: 'fa-solid fa-paragraph',
  'list-ordered': 'fa-solid fa-list-ol',
  divider: 'fa-solid fa-minus',
  bold: 'fa-solid fa-bold',
  italic: 'fa-solid fa-italic',
  link: 'fa-solid fa-link',
  strike: 'fa-solid fa-strikethrough',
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
