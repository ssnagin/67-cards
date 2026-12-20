<script setup lang="ts">
import AppIcon from '~/components/base/AppIcon.vue'
import type { Deck } from '~/types/content/deck'
import type { GameStage } from '~/types/content/game'
import {
  stageDeckWarning as formatStageDeckWarning,
  stageDisplayTitle as formatStageTitle,
  type StageCollectionInfo,
  type StageDeckStatuses,
} from '~/utils/game-editor/stagePresentation'
import QuizSettings from '~/components/workspace/game-editor/stages/QuizSettings.vue'
import JeopardySettings from '~/components/workspace/game-editor/stages/JeopardySettings.vue'
import MarketSettings from '~/components/workspace/game-editor/stages/MarketSettings.vue'
import RouletteSettings from '~/components/workspace/game-editor/stages/RouletteSettings.vue'
import CaseSettings from '~/components/workspace/game-editor/stages/CaseSettings.vue'
import AuctionSettings from '~/components/workspace/game-editor/stages/AuctionSettings.vue'

const props = defineProps<{
  stage: GameStage
  localMode: boolean
  pending: boolean
  stageDirty: boolean
  collections: Deck[]
  collectionsById: ReadonlyMap<string, StageCollectionInfo>
  deckStatuses: StageDeckStatuses
  loadingCollections: boolean
  collectionsError: string
  error: string
  eventId: string
}>()
const stageForm = defineModel<GameStage>('stageForm', { required: true })
const emit = defineEmits<{
  'change-collection': [stageId: string, deckId: string]
  save: []
  reset: [stage: GameStage]
  close: []
  remove: [stage: GameStage]
}>()

const displayTitle = computed(() => formatStageTitle(props.stage, props.collectionsById))
const deckWarning = computed(() => formatStageDeckWarning(props.stage, props.collectionsById, props.deckStatuses))
const quizCollectionOptions = computed(() => props.collections
  .filter(item => item.type === 'QUIZ')
  .map(item => ({ label: item.title, value: item.id })))
</script>

<template>
  <div class="space-y-5 border-t-2 border-divider bg-surface p-4 sm:p-5">
    <h3 class="sr-only">Настройки этапа «{{ displayTitle }}»</h3>
    <div v-if="(stage.type === 'QUIZ' && collectionsById.has(stage.deckId ?? '')) || (stageForm.jeopardy && stageForm.deckId)" class="flex flex-wrap items-center gap-2">
      <NuxtLink v-if="stage.type === 'QUIZ' && collectionsById.has(stage.deckId ?? '')" :to="`/decks/${stage.deckId}`" class="link text-sm">Открыть карточки</NuxtLink>
      <NuxtLink v-if="stageForm.jeopardy && stageForm.deckId" :to="`/decks/${stageForm.deckId}`" class="link text-sm">Редактировать категории и карточки</NuxtLink>
    </div>

    <p v-if="deckWarning" class="rounded-control border-2 border-danger/40 bg-red-50 px-3 py-2 text-sm font-semibold text-danger" role="alert">{{ deckWarning }}</p>

    <label v-if="!localMode && stage.type === 'QUIZ'" class="block text-sm font-semibold">
      Прикрепить или заменить коллекцию
      <USelectMenu
        class="mt-1.5"
        :model-value="stage.deckId ?? ''"
        :options="quizCollectionOptions"
        value-attribute="value"
        searchable
        searchable-placeholder="Поиск коллекции"
        placeholder="Выберите коллекцию"
        :disabled="stageDirty || loadingCollections || !!collectionsError"
        @update:model-value="emit('change-collection', stage.id, $event)"
      >
        <template #empty>Подходящих коллекций нет.</template>
        <template #option-empty="{ query }">Ничего не найдено по «{{ query }}»</template>
      </USelectMenu>
    </label>

    <form class="space-y-5" @submit.prevent="emit('save')">
      <QuizSettings v-if="stageForm.quiz" v-model="stageForm.quiz" />
      <JeopardySettings v-if="stageForm.jeopardy" v-model="stageForm.jeopardy">
        <slot name="jeopardy-extra" />
      </JeopardySettings>
      <MarketSettings v-if="stageForm.market" v-model="stageForm.market" :event-id="eventId" />
      <RouletteSettings v-if="stageForm.roulette" v-model="stageForm.roulette" />
      <CaseSettings v-if="stageForm.caseSettings" v-model="stageForm.caseSettings" />
      <AuctionSettings v-if="stageForm.auction" v-model="stageForm.auction" :event-id="eventId" />

      <div class="flex flex-wrap items-center gap-3">
        <button type="submit" class="btn-primary" :disabled="pending">Сохранить настройки</button>
        <button v-if="stageDirty" type="button" class="btn-ghost" @click="emit('reset', stage)">Отменить изменения</button>
        <p class="text-sm font-semibold" :class="error && stageDirty ? 'text-danger' : 'text-muted'" :role="error && stageDirty ? 'alert' : 'status'">{{ error && stageDirty ? error : stageDirty ? 'Ожидаем сохранения изменений…' : 'Настройки сохранены.' }}</p>
      </div>
    </form>

    <div class="flex flex-wrap items-center justify-between gap-2 border-t-2 border-dashed border-divider pt-4">
      <button type="button" class="icon-btn !text-danger" :disabled="pending" aria-label="Удалить этап" title="Удалить этап" @click="emit('remove', stage)">
        <AppIcon name="trash" :size="15" />
      </button>
      <button type="button" class="icon-btn" aria-label="Свернуть настройки" title="Свернуть настройки" @click="emit('close')">
        <AppIcon name="chevron-up" :size="16" />
      </button>
    </div>
  </div>
</template>
