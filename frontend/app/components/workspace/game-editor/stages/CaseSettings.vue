<script setup lang="ts">
import AppIcon from '~/components/base/AppIcon.vue'
import NumberInput from '~/components/ui/NumberInput.vue'
import type { GameStage } from '~/types/content/game'
import { createCaseSector } from '~/utils/game-editor/stageFactories'
import { moveItemBy } from '~/utils/game-editor/stageOrder'

type CaseSettings = NonNullable<GameStage['caseSettings']>
type CaseSector = CaseSettings['sectors'][number]

const settings = defineModel<CaseSettings>({ required: true })

function addSector() {
  settings.value.sectors.push(createCaseSector())
}

function changeKind(sector: CaseSector, kind: string) {
  if (kind !== 'POINTS' && kind !== 'PERCENT') return
  sector.kind = kind
  if (kind === 'POINTS') { sector.amount ??= 100; sector.minPercent = null; sector.maxPercent = null }
  else { sector.amount = null; sector.minPercent ??= 10; sector.maxPercent ??= 30 }
}

function setNumber(sector: CaseSector, field: 'amount' | 'minPercent' | 'maxPercent', value: string | number) {
  const parsed = typeof value === 'number' ? value : Number(value)
  sector[field] = Number.isFinite(parsed) ? parsed : 0
}

function moveSector(index: number, direction: number) {
  settings.value.sectors = moveItemBy(settings.value.sectors, index, direction)
}
</script>

<template>
  <fieldset class="min-w-0 space-y-4 rounded-control bg-canvas p-4">
    <legend class="sr-only">Кейс</legend>
    <label class="block max-w-xs text-sm font-semibold">Запуск этапа
      <USelect
        class="mt-1.5"
        :model-value="settings.launchMode"
        :options="[{ label: 'Автоматически после отсчёта', value: 'AUTO' }, { label: 'По кнопке ведущего', value: 'HOST' }]"
        @update:model-value="settings.launchMode = $event === 'HOST' ? 'HOST' : 'AUTO'"
      />
    </label>
    <p class="text-sm leading-6 text-muted">У каждого активного игрока свой серверный бросок по весам секторов. Эффект применяется к балансу каждого игрока отдельно; на положительный результат действуют модификаторы динамического баланса. Баланс может стать отрицательным.</p>

    <div v-for="(sector, sectorIndex) in settings.sectors" :key="sector.id" class="space-y-3 rounded-control border-2 border-divider bg-surface p-4">
      <div class="flex items-center justify-between gap-2">
        <span class="text-xs font-bold uppercase tracking-wider text-muted">Сектор {{ sectorIndex + 1 }}</span>
        <div class="flex flex-wrap gap-1">
          <button type="button" class="icon-btn !h-9 !w-9" :disabled="sectorIndex === 0" aria-label="Переместить сектор выше" @click="moveSector(sectorIndex, -1)"><AppIcon name="chevron-up" :size="14" /></button>
          <button type="button" class="icon-btn !h-9 !w-9" :disabled="sectorIndex === settings.sectors.length - 1" aria-label="Переместить сектор ниже" @click="moveSector(sectorIndex, 1)"><AppIcon name="chevron-down" :size="14" /></button>
          <button type="button" class="icon-btn !h-9 !w-9 hover:!border-danger/40 hover:!text-danger" aria-label="Удалить сектор" @click="settings.sectors.splice(sectorIndex, 1)"><AppIcon name="trash" :size="15" /></button>
        </div>
      </div>
      <label class="block text-sm font-semibold">Название сектора<UInput v-model="sector.title" maxlength="200" placeholder="Например, «Крупный выигрыш»" required class="settings-input" /></label>
      <div class="grid gap-3 sm:grid-cols-3">
        <label class="block text-sm font-semibold">Вес<NumberInput v-model.number="sector.weight" min="0" max="1000000" required class="settings-input" /></label>
        <label class="block text-sm font-semibold">Эффект
          <USelect class="mt-1.5" :model-value="sector.kind" :options="[{ label: 'Баллы (±)', value: 'POINTS' }, { label: 'Процент от баланса', value: 'PERCENT' }]" @update:model-value="changeKind(sector, String($event))" />
        </label>
        <label v-if="sector.kind === 'POINTS'" class="block text-sm font-semibold">Баллы (можно минус)<NumberInput :model-value="sector.amount ?? 0" min="-1000000000" max="1000000000" required class="settings-input" @update:model-value="setNumber(sector, 'amount', $event)" /></label>
      </div>
      <div v-if="sector.kind === 'PERCENT'" class="grid gap-3 sm:grid-cols-2">
        <label class="block text-sm font-semibold">Минимальный процент<NumberInput :model-value="sector.minPercent ?? 0" min="-100" max="1000" required class="settings-input" @update:model-value="setNumber(sector, 'minPercent', $event)" /></label>
        <label class="block text-sm font-semibold">Максимальный процент<NumberInput :model-value="sector.maxPercent ?? 0" min="-100" max="1000" required class="settings-input" @update:model-value="setNumber(sector, 'maxPercent', $event)" /></label>
        <p class="text-sm text-muted sm:col-span-2">Игроку случайно выпадает процент из диапазона; итог — этот процент от его текущего баланса. Отрицательные значения списывают баллы.</p>
      </div>
    </div>
    <button type="button" class="icon-btn" aria-label="Добавить сектор" title="Добавить сектор" @click="addSector"><AppIcon name="plus" :size="15" /></button>
  </fieldset>
</template>
