<script setup lang="ts">
import NumberInput from '~/components/ui/NumberInput.vue'

const props = defineProps<{
  disabled: boolean
  submitDisabled: boolean
  accepted: number
  min: number
  max: number
}>()

const emit = defineEmits<{
  submit: []
}>()

const draftBet = defineModel<number>({ required: true })
</script>

<template>
  <form class="mt-3 flex flex-wrap items-end gap-2" @submit.prevent="emit('submit')">
    <label class="flex items-center gap-2 text-sm font-semibold">Ставка
      <NumberInput v-model.number="draftBet" class="!w-28" :min="0" :max="props.max" required :disabled="props.disabled" />
    </label>
    <button type="submit" :disabled="props.submitDisabled || props.disabled" class="btn-primary !min-h-10 !px-3 !py-1.5">Поставить</button>
    <span class="text-xs text-muted">Принято: {{ props.accepted }} · минимум {{ props.min }} · максимум {{ props.max }}</span>
  </form>
</template>
