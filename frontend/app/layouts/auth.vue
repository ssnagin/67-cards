<script setup lang="ts">
/**
 * Layout экранов входа и регистрации: минимальная шапка с логотипом и слот контента.
 */
import AppHeader from '~/components/workspace/AppHeader.vue'
</script>

<template>
  <div class="min-h-dvh bg-canvas font-sans text-content">
    <AppHeader variant="minimal" />
    <slot />
  </div>
</template>
