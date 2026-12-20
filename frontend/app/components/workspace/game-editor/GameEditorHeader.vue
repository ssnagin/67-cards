<script setup lang="ts">
import AppIcon from '~/components/base/AppIcon.vue'
import StatusBadge from '~/components/ui/StatusBadge.vue'

type SaveStatus = { text: string; tone: 'success' | 'warning' | 'error' | 'info' }

const props = defineProps<{
  gameTitle: string
  localMode: boolean
  renaming: boolean
  pending: boolean
  gameSettingsOpen: boolean
  saveStatus: SaveStatus
  stageCount: number
}>()
const title = defineModel<string>('title', { required: true })
const emit = defineEmits<{
  'title-input': []
  rename: []
  'cancel-rename': []
  'toggle-rename': []
  'toggle-settings': []
  play: []
}>()

const badgeTone = computed(() => {
  if (props.saveStatus.tone === 'success') return 'sage'
  if (props.saveStatus.tone === 'error') return 'danger'
  if (props.saveStatus.tone === 'warning') return 'orange'
  return 'teal'
})
const badgeIcon = computed(() => {
  if (props.saveStatus.tone === 'success') return '✓'
  if (props.saveStatus.tone === 'warning') return '!'
  if (props.saveStatus.tone === 'error') return '✕'
  return '…'
})
const stageLabel = computed(() => {
  const count = props.stageCount
  return count === 1 ? 'этап' : (count >= 2 && count <= 4) ? 'этапа' : 'этапов'
})

function onTitleInput(value: string | number) {
  title.value = String(value)
  emit('title-input')
}
</script>

<template>
  <div class="retro-panel">
    <div class="flex flex-wrap items-start justify-between gap-4">
      <div class="min-w-0 flex-1">
        <h1 id="game-title" class="mt-1 min-w-0">
          <UInput
            v-if="renaming"
            :model-value="title"
            autofocus
            maxlength="200"
            aria-label="Название игры"
            class="settings-input !text-xl font-bold sm:!text-2xl"
            @update:model-value="onTitleInput"
            @blur="emit('rename')"
            @keydown.enter.prevent="emit('rename')"
            @keydown.esc="emit('cancel-rename')"
          />
          <button
            v-else-if="!localMode"
            type="button"
            class="heading-display min-h-11 max-w-full cursor-text break-words rounded-control text-left text-2xl leading-tight transition-colors hover:text-brand-primary focus-visible:outline focus-visible:outline-2 focus-visible:outline-focus sm:text-3xl"
            :aria-label="`Изменить название игры «${gameTitle}»`"
            title="Нажмите на название, чтобы изменить его"
            @click="emit('toggle-rename')"
          >
            {{ gameTitle }}
          </button>
          <span v-else class="heading-display break-words text-2xl leading-tight sm:text-3xl">{{ gameTitle }}</span>
        </h1>
        <div class="mt-3 flex flex-wrap items-center gap-2">
          <StatusBadge :tone="badgeTone">
            <span aria-hidden="true">{{ badgeIcon }}</span>
            {{ saveStatus.text }}
          </StatusBadge>
          <StatusBadge v-if="!localMode" tone="navy">{{ stageCount }} {{ stageLabel }}</StatusBadge>
        </div>
      </div>
      <div v-if="!localMode" class="flex flex-wrap items-center gap-2">
        <button type="button" class="icon-btn" :disabled="pending" :aria-expanded="gameSettingsOpen" aria-label="Общие настройки" title="Общие настройки" @click="emit('toggle-settings')">
          <AppIcon name="settings" :size="16" />
        </button>
        <button type="button" class="btn-primary play-cta min-h-12 px-5 gap-2.5 text-base rounded-control" :disabled="pending" aria-label="Играть" title="Играть" @click="emit('play')">
          <AppIcon name="play" :size="16" />
          <span class="font-bold">Играть</span>
        </button>
      </div>
    </div>
    <slot name="notice" />
  </div>
</template>

<style scoped>
/* Главное действие редактора: блик при наведении и короткое прижатие при нажатии. */
.play-cta {
  position: relative;
  overflow: hidden;
}

.play-cta::after {
  content: '';
  position: absolute;
  top: 0;
  left: -100%;
  width: 100%;
  height: 100%;
  background: linear-gradient(90deg, transparent, rgba(255, 255, 255, 0.3), transparent);
  transition: left 0.45s ease;
}

.play-cta:hover::after {
  left: 100%;
}

@keyframes play-nudge {
  0% { transform: translateX(0); }
  50% { transform: translateX(2px); }
  100% { transform: translateX(0); }
}

.play-cta:hover :deep(svg) {
  animation: play-nudge 0.45s ease;
}

.play-cta:active {
  transform: translateY(1px) scale(0.97);
}

.play-cta:active :deep(svg) {
  transform: scale(0.95) rotate(2deg);
}

@media (prefers-reduced-motion: reduce) {
  .play-cta::after,
  .play-cta:hover :deep(svg),
  .play-cta:active,
  .play-cta:active :deep(svg) {
    animation: none !important;
    transition: none !important;
    transform: none !important;
  }
}
</style>
