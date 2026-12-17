<script setup lang="ts">
import icon0 from '~/assets/icons/solid/layer-group.svg?raw'
import icon1 from '~/assets/icons/solid/gear.svg?raw'
import icon2 from '~/assets/icons/solid/chevron-down.svg?raw'
import icon3 from '~/assets/icons/solid/chevron-up.svg?raw'
import icon4 from '~/assets/icons/regular/clock.svg?raw'
import icon5 from '~/assets/icons/solid/arrow-right.svg?raw'
import icon6 from '~/assets/icons/solid/arrow-left.svg?raw'
import icon7 from '~/assets/icons/solid/sliders.svg?raw'
import icon8 from '~/assets/icons/solid/ellipsis-vertical.svg?raw'
import icon9 from '~/assets/icons/regular/image.svg?raw'
import icon10 from '~/assets/icons/solid/lock.svg?raw'
import icon11 from '~/assets/icons/regular/eye.svg?raw'
import icon12 from '~/assets/icons/solid/check.svg?raw'
import icon13 from '~/assets/icons/solid/arrow-right-from-bracket.svg?raw'
import icon14 from '~/assets/icons/regular/user.svg?raw'
import icon15 from '~/assets/icons/solid/plus.svg?raw'
import icon16 from '~/assets/icons/regular/trash-can.svg?raw'
import icon17 from '~/assets/icons/solid/pen.svg?raw'
import icon18 from '~/assets/icons/solid/play.svg?raw'
import icon19 from '~/assets/icons/regular/circle-question.svg?raw'
import icon20 from '~/assets/icons/solid/table.svg?raw'
import icon21 from '~/assets/icons/solid/arrows-rotate.svg?raw'
import icon22 from '~/assets/icons/solid/triangle-exclamation.svg?raw'
import icon23 from '~/assets/icons/solid/xmark.svg?raw'
import icon24 from '~/assets/icons/solid/list-ul.svg?raw'
import icon25 from '~/assets/icons/solid/grip-vertical.svg?raw'
import icon26 from '~/assets/icons/solid/heading.svg?raw'
import icon27 from '~/assets/icons/solid/paragraph.svg?raw'
import icon28 from '~/assets/icons/solid/list-ol.svg?raw'
import icon29 from '~/assets/icons/solid/minus.svg?raw'
import icon30 from '~/assets/icons/solid/bold.svg?raw'
import icon31 from '~/assets/icons/solid/italic.svg?raw'
import icon32 from '~/assets/icons/solid/link.svg?raw'
import icon33 from '~/assets/icons/solid/strikethrough.svg?raw'
import icon34 from '~/assets/icons/solid/chart.svg?raw'
import icon35 from '~/assets/icons/solid/coins.svg?raw'
import icon36 from '~/assets/icons/solid/gavel.svg?raw'
import icon37 from '~/assets/icons/solid/users.svg?raw'
import icon38 from '~/assets/icons/solid/dice.svg?raw'
import icon39 from '~/assets/icons/solid/ranking-star.svg?raw'

export type IconName =
  | 'cards' | 'chevron-down' | 'chevron-up' | 'clock' | 'arrow-right' | 'arrow-left' | 'sliders'
  | 'ellipsis-vertical' | 'image' | 'lock' | 'eye' | 'check' | 'logout' | 'user' | 'plus' | 'trash' | 'pen'
  | 'help' | 'table' | 'sync' | 'warning' | 'xmark' | 'list' | 'grip' | 'play'
  | 'settings' | 'heading' | 'paragraph' | 'list-ordered' | 'divider' | 'bold' | 'italic' | 'link' | 'strike'
  | 'chart' | 'coins' | 'gavel' | 'users' | 'dice' | 'ranking'

// SVG-файлы Font Awesome включены в сборку и не зависят от загрузки webfont.
const icons: Record<IconName, string> = {
  cards: icon0,
  settings: icon1,
  'chevron-down': icon2,
  'chevron-up': icon3,
  clock: icon4,
  'arrow-right': icon5,
  'arrow-left': icon6,
  sliders: icon7,
  'ellipsis-vertical': icon8,
  image: icon9,
  lock: icon10,
  eye: icon11,
  check: icon12,
  logout: icon13,
  user: icon14,
  plus: icon15,
  trash: icon16,
  pen: icon17,
  play: icon18,
  help: icon19,
  table: icon20,
  sync: icon21,
  warning: icon22,
  xmark: icon23,
  list: icon24,
  grip: icon25,
  heading: icon26,
  paragraph: icon27,
  'list-ordered': icon28,
  divider: icon29,
  bold: icon30,
  italic: icon31,
  link: icon32,
  strike: icon33,
  chart: icon34,
  coins: icon35,
  gavel: icon36,
  users: icon37,
  dice: icon38,
  ranking: icon39,
}
const props = defineProps<{ name: IconName; size?: number }>()
const size = computed(() => props.size ?? 24)
</script>

<template>
  <!-- SVG импортируются из пакета при сборке, пользовательский HTML здесь не используется. -->
  <!-- eslint-disable-next-line vue/no-v-html -->
  <span class="app-icon" :style="{ width: `${size}px`, height: `${size}px` }" aria-hidden="true" v-html="icons[name]" />
</template>

<style scoped>
.app-icon { display: inline-flex; flex: none; align-items: center; justify-content: center; line-height: 1; }
.app-icon :deep(svg) { display: block; width: 100%; height: 100%; fill: currentColor; }
</style>
