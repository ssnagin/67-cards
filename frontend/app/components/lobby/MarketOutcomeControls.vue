<script setup lang="ts">
import type { GameView } from '~/utils/apiEndpoints'

const props = defineProps<{
  game: GameView
  busy: boolean
  disconnected?: boolean
}>()

const emit = defineEmits<{
  action: ['reveal-preset' | 'start-video' | 'skip-video']
}>()

const confirmPreset = defineModel<boolean>('confirmPreset', { required: true })
const confirmSkipVideo = defineModel<boolean>('confirmSkipVideo', { required: true })
</script>

<template>
  <div v-if="game.presetOutcomeEnabled && !game.marketVideoAvailable" class="mt-4">
    <button v-if="!confirmPreset" type="button" class="btn-primary" :disabled="props.busy || props.disconnected" @click="confirmPreset = true">Раскрыть заданный исход</button>
    <div v-else class="rounded-control border-2 border-divider bg-surface p-4" role="group" aria-label="Подтвердить раскрытие результата">
      <p class="text-sm font-semibold">Раскрыть заданный исход и начислить баллы? Результат нельзя изменить.</p>
      <div class="mt-3 flex flex-wrap gap-2"><button type="button" class="btn-primary" :disabled="props.busy || props.disconnected" @click="emit('action', 'reveal-preset')">Подтвердить</button><button type="button" class="btn-ghost" :disabled="props.busy" @click="confirmPreset = false">Отмена</button></div>
    </div>
  </div>
  <div v-else-if="game.marketVideoAvailable" class="mt-4 space-y-3">
    <button v-if="!game.marketVideoStarted" type="button" class="btn-primary" :disabled="props.busy || props.disconnected" @click="emit('action', 'start-video')">Показать видео на презентации</button>
    <p v-else class="text-sm font-semibold" role="status">Видео запущено. После его окончания исход раскроется автоматически.</p>
    <button v-if="!confirmSkipVideo" type="button" class="btn-ghost" :disabled="props.busy || props.disconnected" @click="confirmSkipVideo = true">Раскрыть исход без видео</button>
    <div v-else class="rounded-control border-2 border-divider bg-surface p-4" role="group" aria-label="Подтвердить раскрытие без видео">
      <p class="text-sm font-semibold">Пропустить видео и раскрыть исход? Баллы будут начислены, отменить это нельзя.</p>
      <div class="mt-3 flex flex-wrap gap-2"><button type="button" class="btn-danger" :disabled="props.busy || props.disconnected" @click="emit('action', 'skip-video')">Пропустить и раскрыть</button><button type="button" class="btn-ghost" :disabled="props.busy" @click="confirmSkipVideo = false">Отмена</button></div>
    </div>
  </div>
</template>
