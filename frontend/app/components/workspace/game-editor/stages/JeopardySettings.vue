<script setup lang="ts">
import NumberInput from '~/components/ui/NumberInput.vue'
import type { GameStage } from '~/types/content/game'

const jeopardy = defineModel<NonNullable<GameStage['jeopardy']>>({ required: true })
</script>

<template>
  <fieldset class="min-w-0 space-y-4 rounded-control bg-canvas p-4">
    <legend class="sr-only">Правила «Своей игры»</legend>
    <p class="text-sm leading-6 text-muted">Категории и стоимость вопросов задаются в коллекции. Право ответа получает первый нажавший «Готов».</p>
    <fieldset class="space-y-2 rounded-control border-2 border-divider bg-surface p-3">
      <legend class="px-1 text-sm font-bold">Выбор вопроса</legend>
      <label class="flex min-h-11 items-center gap-2 text-sm"><input v-model="jeopardy.selectionMode" type="radio" value="HOST" name="jeopardy-selection"> Выбирает ведущий</label>
      <label class="flex min-h-11 items-center gap-2 text-sm"><input v-model="jeopardy.selectionMode" type="radio" value="VOTE" name="jeopardy-selection"> Общее голосование</label>
      <label class="flex min-h-11 items-center gap-2 text-sm"><input v-model="jeopardy.selectionMode" type="radio" value="ROUND_ROBIN" name="jeopardy-selection"> Игроки по очереди</label>
      <fieldset v-if="jeopardy.selectionMode === 'VOTE'" class="ml-4 border-l-2 border-divider pl-4">
        <legend class="text-sm font-bold">Завершение голосования</legend>
        <label class="flex min-h-11 items-center gap-2 text-sm"><input v-model="jeopardy.voteCloseMode" type="radio" value="ALL" name="jeopardy-vote-close"> Когда проголосуют все игроки</label>
        <label class="flex min-h-11 items-center gap-2 text-sm"><input v-model="jeopardy.voteCloseMode" type="radio" value="HOST" name="jeopardy-vote-close"> По решению ведущего</label>
        <p class="text-sm text-muted">При равенстве голосов сервер случайно выберет один из лидирующих вопросов.</p>
      </fieldset>
    </fieldset>
    <div class="grid gap-4 sm:grid-cols-2">
      <label class="block text-sm font-semibold">Время приёма готовности, сек.<NumberInput v-model.number="jeopardy.seconds" min="1" max="3600" required class="settings-input" /></label>
      <label class="block text-sm font-semibold">Начисление за устный ответ, % от стоимости<NumberInput v-model.number="jeopardy.manualBonusPercent" min="100" max="1000" required class="settings-input" /></label>
      <div class="sm:col-span-2">
        <label class="flex min-h-11 items-center gap-2 text-sm font-semibold"><UCheckbox :model-value="jeopardy.wrongPenalty === null" @update:model-value="jeopardy.wrongPenalty = $event ? null : 0" /> Штраф равен стоимости вопроса</label>
        <label v-if="jeopardy.wrongPenalty !== null" class="mt-2 block max-w-xs text-sm font-semibold">Фиксированный штраф за неверный ответ<NumberInput v-model.number="jeopardy.wrongPenalty" min="0" max="1000000" required class="settings-input" /></label>
        <p class="mt-1 text-sm text-muted">Ноль отключает штраф. Карточки с вариантами проверяются автоматически, карточки без вариантов оценивает ведущий.</p>
      </div>
    </div>
    <slot />
  </fieldset>
</template>
