<script setup lang="ts">
import BrandLogo from '~/components/brand/BrandLogo.vue'
import useAppAuth from '~/composables/auth/useAppAuth'

definePageMeta({ layout: false })
useHead({ title: '67 Cards — Вход' })
const auth = useAppAuth()
// Players can open the entry screen even if account verification is unavailable.
try {
  await auth.ensureInitialized()
  if (auth.status.value === 'authenticated') await navigateTo('/cards', { replace: true })
} catch { /* The join screen reports connection problems when the player continues. */ }
</script>

<template>
  <main class="grid min-h-dvh place-items-center bg-canvas px-4 py-10 font-sans text-content">
    <section class="retro-panel w-full max-w-xl text-center !shadow-retro-lg" aria-labelledby="welcome-title">
      <div class="flex justify-center"><BrandLogo to="/" /></div>
      <h1 id="welcome-title" class="heading-display mt-7 text-4xl">Добро пожаловать!</h1>
      <p class="mt-3 text-base leading-6 text-muted">Присоединяйтесь к игре по коду ведущего или войдите в свой аккаунт.</p>
      <div class="mt-7 grid gap-3 sm:grid-cols-2">
        <NuxtLink to="/join" class="btn-primary min-h-12">Присоединиться к игре</NuxtLink>
        <NuxtLink to="/auth/login" class="btn-secondary min-h-12">Войти в аккаунт</NuxtLink>
      </div>
    </section>
  </main>
</template>
