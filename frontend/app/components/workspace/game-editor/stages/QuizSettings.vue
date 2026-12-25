<script setup lang="ts">
import NumberInput from '~/components/ui/NumberInput.vue'
import type { GameStage } from '~/types/content/game'

// Настройки викторины: двусторонняя модель принадлежит форме этапа в родителе.
const quiz = defineModel<NonNullable<GameStage['quiz']>>({ required: true })
</script>

<template>
  <fieldset class="min-w-0 rounded-control bg-canvas p-4">
    <legend class="sr-only">Правила викторины</legend>
    <div class="grid gap-4 sm:grid-cols-2">
      <label class="block text-sm font-semibold">Время ответа, сек.<NumberInput v-model.number="quiz.seconds" class="settings-input" min="1" max="3600" required /></label>
      <label class="block text-sm font-semibold">Баллы за верный ответ<NumberInput v-model.number="quiz.points" class="settings-input" min="0" max="1000000" required /></label>
      <label class="block text-sm font-semibold">Максимальный бонус за скорость<NumberInput v-model.number="quiz.speedBonus" class="settings-input" min="0" max="1000000" required /></label>
      <label class="block text-sm font-semibold">Штраф за неверный ответ<NumberInput v-model.number="quiz.wrongPenalty" class="settings-input" min="0" max="1000000" required /></label>
    </div>
    <p class="mt-3 text-sm text-muted">Бонус за скорость линейно уменьшается от максимума до нуля за отведённое время. Время и начисления считает сервер.</p>
  </fieldset>
</template>
