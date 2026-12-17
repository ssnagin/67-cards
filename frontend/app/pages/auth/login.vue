<script setup lang="ts">
import AuthForm from '~/components/auth/AuthForm.vue'
import guest from '~/middleware/auth/01.guest'

definePageMeta({ layout: 'auth', middleware: guest })
useHead({ title: 'Вход — 67 Cards' })
</script>

<template>
  <div>
    <div class="mx-auto max-w-[460px] px-4 pt-6 sm:px-0">
      <NuxtLink to="/join" class="btn-secondary min-h-11 w-full">Присоединиться к игре по коду</NuxtLink>
    </div>
    <AuthForm mode="login" />
  </div>
</template>
