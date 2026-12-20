<script setup lang="ts">
import type { LegacyGame } from '~/types/content/game'

defineProps<{
  localGame?: LegacyGame
  pending: boolean
  loadingCollections: boolean
}>()
const emit = defineEmits<{ transfer: [] }>()
</script>

<template>
  <div v-if="localGame" class="mt-4 rounded-control border-2 border-orange-300 bg-orange-50 p-4">
    <p class="text-sm font-semibold text-orange-800">Локальный черновик доступен только в этом браузере.</p>
    <p class="mt-1 text-sm leading-5 text-orange-800">После переноса на сервер запись удалится из браузера. Недоступные коллекции сохранятся как ссылки — их можно заменить после переноса.</p>
    <button type="button" class="btn-primary mt-3" :disabled="pending || loadingCollections" @click="emit('transfer')">
      Перенести на сервер
    </button>
    <details class="mt-4 rounded-control border-2 border-divider bg-surface/70">
      <summary class="min-h-11 cursor-pointer px-3 py-2 text-sm font-semibold">Показать исходные данные черновика</summary>
      <pre class="mt-2 whitespace-pre-wrap break-all rounded-control bg-raised p-3 text-xs">{{ JSON.stringify(localGame, null, 2) }}</pre>
    </details>
  </div>
</template>
