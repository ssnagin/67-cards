<script setup lang="ts">
/**
 * Основной layout приложения: растягивает контент на высоту экрана и следит
 * за потерей подтверждённой сессии, перенаправляя пользователя на вход.
 */
import useAppAuth from '~/composables/auth/useAppAuth'

const { user } = useAppAuth()

// Потеря подтверждённой сессии отправляет пользователя на страницу входа.
watch(user, (current, previous) => {
  if (!current && previous) void navigateTo({ path: '/auth/login', query: { expired: '1' } }, { replace: true })
})
</script>

<template>
  <div class="min-h-dvh bg-canvas font-sans text-content">
    <slot />
  </div>
</template>
