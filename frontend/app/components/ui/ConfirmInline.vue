<script setup lang="ts">
// Встроенное подтверждение опасного действия: описывает последствия и необратимость.
withDefaults(defineProps<{
  title: string
  text: string
  confirmLabel?: string
  cancelLabel?: string
  busy?: boolean
  danger?: boolean
}>(), { confirmLabel: 'Подтвердить', cancelLabel: 'Отмена', danger: true })
defineEmits<{ confirm: []; cancel: [] }>()
</script>

<template>
  <div class="rounded-control border-2 p-4 text-left" :class="danger ? 'border-danger/50 bg-red-50/70' : 'border-divider bg-raised/60'" role="group" :aria-label="title">
    <p class="font-bold text-content">{{ title }}</p>
    <p class="mt-1 text-sm leading-5 text-muted">{{ text }}</p>
    <div class="mt-3 flex flex-wrap gap-2">
      <button type="button" class="btn-danger-solid" :disabled="busy" @click="$emit('confirm')">{{ busy ? 'Выполняем…' : confirmLabel }}</button>
      <button type="button" class="btn-ghost" :disabled="busy" @click="$emit('cancel')">{{ cancelLabel }}</button>
    </div>
  </div>
</template>
