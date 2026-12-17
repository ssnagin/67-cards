<script setup lang="ts">
defineProps<{ title: string; subtitle?: string; eyebrow?: string }>()
</script>

<template>
  <header class="flex flex-wrap items-end justify-between gap-4">
    <div class="min-w-0">
      <p v-if="eyebrow" class="eyebrow">{{ eyebrow }}</p>
      <h1 class="heading-display mt-1 break-words text-3xl leading-tight sm:text-[40px] sm:leading-[1.1]">{{ title }}</h1>
      <p v-if="subtitle" class="mt-2 max-w-2xl text-[15px] leading-6 text-muted sm:text-base">{{ subtitle }}</p>
    </div>
    <div v-if="$slots.actions" class="flex flex-wrap items-center gap-2">
      <slot name="actions" />
    </div>
  </header>
</template>
