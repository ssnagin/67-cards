<script setup lang="ts">
import MediaUpload from '~/components/content/MediaUpload.vue'
import MarketVideoUpload from '~/components/content/MarketVideoUpload.vue'
import NumberInput from '~/components/ui/NumberInput.vue'
import type { GameStage } from '~/types/content/game'

defineProps<{ eventId: string }>()
const market = defineModel<NonNullable<GameStage['market']>>({ required: true })
</script>

<template>
  <fieldset class="min-w-0 space-y-4 rounded-control bg-canvas p-4">
    <legend class="sr-only">Рынок прогнозов</legend>
    <div class="grid gap-4 sm:grid-cols-2">
      <label class="block text-sm font-semibold sm:col-span-2">Событие<UTextarea v-model="market.question" class="settings-input" :maxlength="500" :rows="2" placeholder="Утонет ли Губка Боб?" /></label>
      <MediaUpload class="sm:col-span-2" :path="`/api/events/${eventId}/images`" :image-id="market.imageId" @update:image-id="market.imageId = $event" />
      <label class="block text-sm font-semibold">Первый исход<UInput v-model="market.outcomeA" class="settings-input" maxlength="200" /></label>
      <label class="block text-sm font-semibold">Второй исход<UInput v-model="market.outcomeB" class="settings-input" maxlength="200" /></label>
      <fieldset class="space-y-1 rounded-control border-2 border-divider bg-surface p-3 sm:col-span-2">
        <legend class="px-1 text-sm font-bold">Как определяется исход</legend>
        <label class="flex min-h-11 items-center gap-2 text-sm"><input v-model="market.presetOutcome" type="radio" :value="null" name="market-outcome" @change="market.videoId = null"> Выбирает ведущий после закрытия ставок</label>
        <label class="flex min-h-11 items-center gap-2 text-sm"><input v-model="market.presetOutcome" type="radio" :value="0" name="market-outcome"> Задан заранее: {{ market.outcomeA || 'первый исход' }}</label>
        <label class="flex min-h-11 items-center gap-2 text-sm"><input v-model="market.presetOutcome" type="radio" :value="1" name="market-outcome"> Задан заранее: {{ market.outcomeB || 'второй исход' }}</label>
        <p class="text-sm text-muted">Игроки не увидят заданный исход до раскрытия результата.</p>
      </fieldset>
      <div class="sm:col-span-2">
        <MarketVideoUpload v-if="market.presetOutcome != null" :event-id="eventId" :video-id="market.videoId" @update:video-id="market.videoId = $event" />
        <div v-else class="rounded-control border-2 border-dashed border-divider bg-surface p-3">
          <p class="text-sm font-bold">Видео раскрытия</p>
          <p class="mt-1 text-sm text-muted">Чтобы загрузить видео, выберите выше заранее заданный исход. После видео он раскроется автоматически.</p>
        </div>
      </div>
      <label class="block text-sm font-semibold">Время ставок, сек.<NumberInput v-model.number="market.seconds" class="settings-input" min="1" max="3600" required /></label>
      <label class="block text-sm font-semibold">Минимальная ставка<NumberInput v-model.number="market.minBet" class="settings-input" min="0" max="1000000" required /></label>
      <p class="self-end text-sm leading-5 text-muted">Максимальная ставка не ограничена: игрок может поставить до своего доступного баланса.</p>
      <div class="flex flex-col gap-1 sm:col-span-2">
        <label class="flex min-h-11 items-center gap-2 text-sm font-semibold"><UCheckbox v-model="market.allowChange" /> Разрешить изменение ставки до закрытия</label>
        <label class="flex min-h-11 items-center gap-2 text-sm font-semibold"><UCheckbox v-model="market.showPool" /> Показывать банк ставок</label>
      </div>
      <label class="block text-sm font-semibold">Если никто не угадал<USelect v-model="market.noWinners" class="settings-input" :options="[{ label: 'Ничего не начислять', value: 'NONE' }, { label: 'Вернуть ставки', value: 'RETURN' }, { label: 'Начислить всем', value: 'REWARD' }, { label: 'Оштрафовать всех', value: 'PENALTY' }]" /></label>
      <label v-if="['REWARD', 'PENALTY'].includes(market.noWinners)" class="block text-sm font-semibold">Сумма на игрока<NumberInput v-model.number="market.noWinnersAmount" class="settings-input" min="0" max="1000000" required /></label>
      <label class="block text-sm font-semibold">Если ставок нет<USelect v-model="market.noBets" class="mt-1.5" :options="[{ label: 'Ничего не делать', value: 'NONE' }, { label: 'Начислить всем', value: 'REWARD' }, { label: 'Оштрафовать всех', value: 'PENALTY' }]" /></label>
      <label v-if="market.noBets !== 'NONE'" class="block text-sm font-semibold">Сумма на игрока<NumberInput v-model.number="market.noBetsAmount" class="settings-input" min="0" max="1000000" required /></label>
    </div>
  </fieldset>
</template>
