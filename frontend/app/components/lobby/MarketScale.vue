<script setup lang="ts">
import type { MarketStats } from '~/utils/apiEndpoints'

const props = defineProps<{ stats: MarketStats; options: { position: number; text: string }[]; display?: boolean }>()
const total = computed(() => props.stats.playersA + props.stats.playersB)
const percentA = computed(() => total.value ? Math.round(100 * props.stats.playersA / total.value) : 0)
const first = computed(() => props.options.find(option => option.position === 0)?.text ?? 'Первый исход')
const second = computed(() => props.options.find(option => option.position === 1)?.text ?? 'Второй исход')
</script>

<template>
  <section class="rounded-control border-2 border-divider bg-surface p-4" aria-label="Распределение ставок">
    <p class="font-bold" :class="display ? 'text-2xl' : 'text-sm'">Распределение игроков</p>
    <p v-if="!total" class="mt-3 text-muted" :class="display ? 'text-xl' : 'text-sm'">Ставок пока нет.</p>
    <template v-else>
      <div class="mt-3 grid grid-cols-2 gap-3" :class="display ? 'text-xl' : 'text-sm'">
        <p class="min-w-0 break-words"><strong>{{ first }}</strong><br>{{ stats.playersA }} · {{ percentA }}%</p>
        <p class="min-w-0 break-words text-right"><strong>{{ second }}</strong><br>{{ stats.playersB }} · {{ 100 - percentA }}%</p>
      </div>
      <div class="mt-3 flex h-5 overflow-hidden rounded-full border-2 border-navy-600 bg-raised" aria-hidden="true">
        <span class="bg-brand-primary" :style="{ width: `${percentA}%` }" />
        <span class="bg-teal-600" :style="{ width: `${100 - percentA}%` }" />
      </div>
      <p class="mt-2 text-muted" :class="display ? 'text-base' : 'text-xs'">Если игрок поставил на оба исхода, он учтён в каждом из них.</p>
    </template>
    <p class="mt-3 font-semibold" :class="display ? 'text-xl' : 'text-sm'">Общий объём ставок: {{ (stats.amountA + stats.amountB).toLocaleString('ru-RU') }} баллов</p>
  </section>
</template>
