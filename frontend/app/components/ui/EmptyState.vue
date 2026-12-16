<script setup lang="ts">
import AppIcon from '~/components/base/AppIcon.vue'
import type { IconName } from '~/components/base/AppIcon.vue'

withDefaults(defineProps<{ title: string; text?: string; icon?: IconName }>(), { text: '', icon: 'cards' })
</script>

<template>
  <div class="empty-state">
    <span class="grid h-14 w-14 place-items-center rounded-2xl border-2 border-divider bg-raised text-brand-primary shadow-retro-sm" aria-hidden="true">
      <AppIcon :name="icon" :size="26" />
    </span>
    <h2 class="heading-display text-xl">{{ title }}</h2>
    <p v-if="text" class="max-w-md text-sm leading-6 text-muted">{{ text }}</p>
    <div v-if="$slots.default" class="mt-2 flex flex-wrap justify-center gap-2">
      <slot />
    </div>
  </div>
</template>
