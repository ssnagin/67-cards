<script setup lang="ts">
import AppIcon from '~/components/base/AppIcon.vue'
import ConfirmInline from '~/components/ui/ConfirmInline.vue'
import type { GameStage } from '~/types/content/game'
import { stageDeckWarning as formatStageDeckWarning, stageDisplayTitle as formatStageTitle, stageSubtitle as formatStageSubtitle, stageTypeCaption as formatStageTypeCaption, type StageCollectionInfo, type StageDeckStatuses } from '~/utils/game-editor/stagePresentation'

const props = defineProps<{
  stage: GameStage
  index: number
  total: number
  pending: boolean
  stageDirty: boolean
  dragging: boolean
  dropTarget: boolean
  removing: boolean
  editing: boolean
  collectionsById: ReadonlyMap<string, StageCollectionInfo>
  deckStatuses: StageDeckStatuses
}>()
const emit = defineEmits<{
  'move-up': []
  'move-down': []
  'start-drag': [event: DragEvent]
  'drag-end': []
  'drag-over': [event: DragEvent]
  'drop': [event: DragEvent]
  'edit': []
  'request-remove': []
  'cancel-remove': []
  'confirm-remove': []
}>()

const displayTitle = computed(() => formatStageTitle(props.stage, props.collectionsById))
const typeCaption = computed(() => formatStageTypeCaption(props.stage, props.collectionsById))
const subtitle = computed(() => formatStageSubtitle(props.stage, props.collectionsById))
const deckWarning = computed(() => formatStageDeckWarning(props.stage, props.collectionsById, props.deckStatuses))
</script>

<template>
  <li
    class="retro-card overflow-hidden transition-all"
    :class="{ 'ring-2 ring-teal-500 ring-offset-2 ring-offset-canvas': dropTarget, 'opacity-50': dragging }"
    @dragover="emit('drag-over', $event)"
    @drop="emit('drop', $event)"
  >
    <div class="flex flex-wrap items-start gap-3 p-4 sm:flex-nowrap sm:items-center">
      <span
        class="hidden h-11 w-10 shrink-0 cursor-grab place-items-center rounded-control text-muted transition-colors hover:bg-raised hover:text-content active:cursor-grabbing sm:grid"
        draggable="true"
        title="Перетащить этап"
        aria-hidden="true"
        @dragstart="emit('start-drag', $event)"
        @dragend="emit('drag-end')"
      >
        <AppIcon name="grip" :size="16" />
      </span>
      <span class="grid h-9 w-9 shrink-0 place-items-center rounded-lg bg-navy-600 font-display text-sm text-peach-100" aria-hidden="true">{{ index + 1 }}</span>
      <div class="min-w-0 flex-1">
        <p v-if="typeCaption" class="text-sm text-muted">{{ typeCaption }}</p>
        <p class="break-words font-bold leading-6 text-content">{{ displayTitle }}</p>
        <p class="text-sm text-muted">{{ subtitle }}</p>
        <p v-if="deckWarning" class="mt-1 text-sm font-semibold text-danger" role="alert"><span aria-hidden="true">! </span>{{ deckWarning }}</p>
      </div>
      <div class="flex w-full flex-wrap items-center gap-1 sm:w-auto sm:shrink-0">
        <button type="button" class="icon-btn" :disabled="index === 0 || stageDirty || pending" :aria-label="`Переместить выше: ${stage.title}`" title="Выше" @click="emit('move-up')">
          <AppIcon name="chevron-up" :size="15" />
        </button>
        <button type="button" class="icon-btn" :disabled="index === total - 1 || stageDirty || pending" :aria-label="`Переместить ниже: ${stage.title}`" title="Ниже" @click="emit('move-down')">
          <AppIcon name="chevron-down" :size="15" />
        </button>
        <button
          type="button"
          class="icon-btn"
          :aria-label="`Настройки этапа «${stage.title}»`"
          :aria-expanded="editing"
          title="Настройки этапа"
          @click="emit('edit')"
        >
          <AppIcon name="settings" :size="16" />
        </button>
        <button type="button" class="icon-btn hover:!border-danger/40 hover:!text-danger" :disabled="pending" :aria-label="`Удалить этап «${stage.title}»`" title="Удалить этап" @click="emit('request-remove')">
          <AppIcon name="trash" :size="16" />
        </button>
      </div>
    </div>

    <div v-if="removing" class="border-t-2 border-divider bg-red-50 p-4">
      <ConfirmInline
        :title="`Удалить этап «${stage.title}»?`"
        text="Этап исчезнет из сценария. Коллекция карточек или лоты останутся на месте, но вернуть этап можно только добавив его заново."
        confirm-label="Удалить этап"
        :busy="pending"
        @confirm="emit('confirm-remove')"
        @cancel="emit('cancel-remove')"
      />
    </div>

    <slot />
  </li>
</template>
