<script setup lang="ts">
import AppIcon from '~/components/base/AppIcon.vue'
import MediaUpload from '~/components/content/MediaUpload.vue'
import NumberInput from '~/components/ui/NumberInput.vue'
import type { GameStage } from '~/types/content/game'
import { createAuctionLot } from '~/utils/game-editor/stageFactories'
import { moveItemBy } from '~/utils/game-editor/stageOrder'

type Auction = NonNullable<GameStage['auction']>

defineProps<{ eventId: string }>()
const auction = defineModel<Auction>({ required: true })
// Nuxt UI применяет оформление к самому select через select-class.
const selectClass = '!min-h-11 !rounded-control !border-2 !border-divider !bg-surface !pl-3.5 !pr-10 !py-2.5 !text-[15px] !leading-5 !text-content !shadow-none !ring-0 hover:!border-navy-300 focus:!border-teal-500 focus:!ring-2 focus:!ring-teal-500/35 disabled:!cursor-not-allowed disabled:!opacity-60'

function addLot() {
  auction.value.lots.push(createAuctionLot())
}

function moveLot(index: number, direction: number) {
  auction.value.lots = moveItemBy(auction.value.lots, index, direction)
}
</script>

<template>
  <fieldset class="min-w-0 space-y-4 rounded-control bg-canvas p-4">
    <legend class="sr-only">Аукцион</legend>
    <div class="grid gap-4 sm:grid-cols-2">
      <label class="block text-sm font-semibold">Завершение торгов
        <USelect v-model="auction.closeMode" class="mt-1.5" :select-class="selectClass" :options="[{ label: 'По таймеру', value: 'TIMED' }, { label: 'Решением ведущего (без таймера)', value: 'HOST' }]" />
      </label>
      <label class="block text-sm font-semibold">Повышение шага
        <USelect v-model="auction.stepType" class="mt-1.5" :select-class="selectClass" :options="[{ label: 'Линейное', value: 'LINEAR' }, { label: 'Экспоненциальное (шаг удваивается)', value: 'EXPONENTIAL' }]" />
      </label>
      <label class="block text-sm font-semibold">Минимальный шаг<NumberInput v-model.number="auction.minimumStep" min="1" max="1000000" required class="settings-input" /></label>
      <template v-if="auction.closeMode === 'TIMED'">
        <label class="block text-sm font-semibold">Время торгов, сек.<NumberInput v-model.number="auction.seconds" min="1" max="3600" required class="settings-input" /></label>
        <label class="block text-sm font-semibold">Продление, если ставка в последние, сек.<NumberInput v-model.number="auction.extensionSeconds" min="0" max="3600" required class="settings-input" /></label>
      </template>
    </div>
    <ul class="list-disc space-y-1 pl-5 text-sm text-muted">
      <li>Первая ставка не ниже начальной цены. Каждая следующая — не меньше текущей плюс шаг; лидер может повысить и свою ставку.</li>
      <li v-if="auction.closeMode === 'TIMED'">Ставка в последние указанные секунды продлевает торги на это же время. Ноль отключает продление.</li>
      <li v-else>Торги закрывает ведущий в любой момент; таймера и продления нет.</li>
      <li>Ставка не может превышать баланс игрока. Побеждает всегда наибольшая принятая ставка; лот без ставок пропускается.</li>
    </ul>
    <div v-for="(lot, lotIndex) in auction.lots" :key="lot.id" class="space-y-3 rounded-control border-2 border-divider bg-surface p-4">
      <div class="flex items-center justify-between gap-2">
        <span class="text-xs font-bold uppercase tracking-wider text-muted">Лот {{ lotIndex + 1 }}</span>
        <div class="flex flex-wrap gap-1">
          <button type="button" class="icon-btn !h-9 !w-9" :disabled="lotIndex === 0" aria-label="Переместить лот выше" @click="moveLot(lotIndex, -1)"><AppIcon name="chevron-up" :size="14" /></button>
          <button type="button" class="icon-btn !h-9 !w-9" :disabled="lotIndex === auction.lots.length - 1" aria-label="Переместить лот ниже" @click="moveLot(lotIndex, 1)"><AppIcon name="chevron-down" :size="14" /></button>
          <button type="button" class="icon-btn !h-9 !w-9 hover:!border-danger/40 hover:!text-danger" aria-label="Удалить лот" @click="auction.lots.splice(lotIndex, 1)"><AppIcon name="trash" :size="15" /></button>
        </div>
      </div>
      <div class="grid gap-3 sm:grid-cols-2">
        <label class="block text-sm font-semibold sm:col-span-2">Название лота<UInput v-model="lot.title" maxlength="200" placeholder="Например, «Ужин с ведущим»" class="settings-input" /></label>
        <label class="block text-sm font-semibold sm:col-span-2">Описание<UTextarea v-model="lot.description" maxlength="1000" class="settings-input" /></label>
        <label class="block text-sm font-semibold sm:col-span-2">Награда или эффект<UInput v-model="lot.reward" maxlength="500" placeholder="Что получит победитель" class="settings-input" /></label>
        <label class="block text-sm font-semibold">Начальная цена<NumberInput v-model.number="lot.startPrice" min="0" max="1000000000" required class="settings-input" /></label>
        <MediaUpload class="sm:col-span-2" :path="`/api/events/${eventId}/images`" :image-id="lot.imageId" @update:image-id="lot.imageId = $event" />
      </div>
    </div>
    <button type="button" class="icon-btn" aria-label="Добавить лот" title="Добавить лот" @click="addLot"><AppIcon name="plus" :size="15" /></button>
  </fieldset>
</template>
