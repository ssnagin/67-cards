<script setup lang="ts">
// Информационное сообщение с текстом и иконкой (не только цветом).
withDefaults(defineProps<{ tone?: 'info' | 'success' | 'warning' | 'error'; title?: string }>(), { tone: 'info', title: '' })
const tones = {
  info: { box: 'border-teal-300 bg-teal-50 text-teal-800', icon: 'i', role: 'status' },
  success: { box: 'border-sage-400 bg-sage-50 text-sage-800', icon: '✓', role: 'status' },
  warning: { box: 'border-orange-300 bg-orange-50 text-orange-800', icon: '!', role: 'status' },
  error: { box: 'border-danger/40 bg-red-50 text-danger', icon: '✕', role: 'alert' },
} as const
</script>

<template>
  <div class="flex items-start gap-3 rounded-control border-2 px-4 py-3 text-sm font-medium leading-5" :class="tones[tone].box" :role="tones[tone].role">
    <span class="mt-0.5 grid h-5 w-5 shrink-0 place-items-center rounded-full border border-current text-[11px] font-bold" aria-hidden="true">{{ tones[tone].icon }}</span>
    <div class="min-w-0 flex-1">
      <p v-if="title" class="font-bold">{{ title }}</p>
      <div><slot /></div>
    </div>
    <div v-if="$slots.actions" class="shrink-0">
      <slot name="actions" />
    </div>
  </div>
</template>
