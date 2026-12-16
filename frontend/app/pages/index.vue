<script setup lang="ts">
import auth from '~/middleware/auth/auth'

// Главная страница ведёт в рабочий раздел «Мои карточки».
definePageMeta({ middleware: auth })
await navigateTo('/cards', { replace: true })
</script>

<template>
  <div class="grid min-h-dvh place-items-center text-muted" role="status">Открываем «Мои карточки»…</div>
</template>
