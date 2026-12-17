<script setup lang="ts">
// Тон бейджа дублируется текстом/иконкой слота, поэтому статус не передаётся только цветом.
withDefaults(defineProps<{ tone?: 'neutral' | 'terracotta' | 'teal' | 'sage' | 'orange' | 'navy' | 'danger' }>(), { tone: 'neutral' })
const tones: Record<string, string> = {
  neutral: '',
  terracotta: 'badge-terracotta',
  teal: 'badge-teal',
  sage: 'badge-sage',
  orange: 'badge-orange',
  navy: 'badge-navy',
  danger: 'border-danger/30 bg-red-50 text-danger',
}
</script>

<template>
  <span class="badge" :class="tones[tone]"><slot /></span>
</template>
