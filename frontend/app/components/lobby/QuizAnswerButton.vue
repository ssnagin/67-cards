<script setup lang="ts">
import type { GameView } from '~/utils/apiEndpoints'

const props = defineProps<{
  option: GameView['options'][number]
  chosenOption: GameView['chosenOption']
  pendingAnswer: number | null
  disabled: boolean
}>()

const emit = defineEmits<{
  select: [position: number]
}>()
</script>

<template>
  <button
    type="button"
    class="block w-full p-3 text-left transition-colors hover:bg-peach-100 focus-visible:outline focus-visible:outline-2 focus-visible:-outline-offset-2 focus-visible:outline-focus disabled:cursor-not-allowed disabled:opacity-60 disabled:hover:bg-transparent"
    :disabled="disabled"
    @click="emit('select', props.option.position)"
  >
    <div class="flex flex-wrap items-center justify-between gap-2">
      <span class="min-w-0 break-words font-semibold">{{ option.text }}</span>
      <span v-if="pendingAnswer === option.position" class="badge badge-navy" role="status">Отправляем…</span>
      <span v-else-if="chosenOption === option.position" class="badge badge-sage">Ответ принят ✓</span>
    </div>
  </button>
</template>
