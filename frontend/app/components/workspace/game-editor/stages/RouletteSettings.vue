<script setup lang="ts">
import NumberInput from '~/components/ui/NumberInput.vue'
import type { GameStage } from '~/types/content/game'

const roulette = defineModel<NonNullable<GameStage['roulette']>>({ required: true })
</script>

<template>
  <fieldset class="min-w-0 space-y-4 rounded-control bg-canvas p-4">
    <legend class="sr-only">Рулетка</legend>
    <div class="grid gap-4 sm:grid-cols-3">
      <label class="block text-sm font-semibold">Время ставок, сек.<NumberInput v-model.number="roulette.seconds" class="settings-input" min="1" max="3600" required /></label>
      <label class="block text-sm font-semibold">Минимальная ставка<NumberInput v-model.number="roulette.minBet" class="settings-input" min="1" max="1000000" required /></label>
    </div>
    <p class="-mt-2 text-sm leading-5 text-muted">Максимальная ставка не ограничена: игрок может поставить до своего свободного баланса.</p>
    <fieldset>
      <legend class="text-sm font-bold text-content">Коэффициенты выплат <span class="font-normal text-muted">(с возвратом ставки)</span></legend>
      <div class="mt-2 grid gap-3 sm:grid-cols-5">
        <label v-for="(label, multiplierIndex) in ['Число', 'Красное', 'Чёрное', 'Чётное', 'Нечётное']" :key="label" class="block text-sm font-semibold">{{ label }}<NumberInput v-model.number="roulette.multipliers[multiplierIndex]" class="settings-input" min="0" max="1000" step="0.01" required /></label>
      </div>
    </fieldset>
    <details class="rounded-control border-2 border-divider bg-surface p-3">
      <summary class="min-h-11 cursor-pointer py-2 text-sm font-bold">Веса секторов</summary>
      <p class="text-sm text-muted">Ноль исключает сектор. При равных весах все числа равновероятны.</p>
      <div class="mt-3 grid grid-cols-3 gap-2 sm:grid-cols-6 lg:grid-cols-8">
        <label v-for="(_, number) in roulette.weights" :key="number" class="block text-xs font-semibold text-muted">{{ number }}<NumberInput v-model.number="roulette.weights[number]" min="0" max="1000000" required class="settings-input !mt-0.5" /></label>
      </div>
    </details>
  </fieldset>
</template>
