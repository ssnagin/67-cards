<script setup lang="ts">
import AppHeader from '~/components/workspace/AppHeader.vue'
import { useApi } from '~/composables/api/useApi'
import { apiEndpoints } from '~/utils/apiEndpoints'
import auth from '~/middleware/auth/auth'

definePageMeta({ middleware: auth })
useHead({ title: '67 Cards — Настройки профиля' })
const api = useApi()
const session = useAuth()
const username = ref('')
const description = ref('')
const email = ref('')
const savedEmail = ref('')
const password = ref('')
const currentPassword = ref('')
const loading = ref(true)
const saving = ref(false)
const error = ref('')
const success = ref('')
async function load() {
  loading.value = true
  error.value = ''
  try {
    const user = await api.request(apiEndpoints.users.me)
    username.value = user.username
    description.value = user.description ?? ''
    email.value = user.email
    savedEmail.value = user.email
  } catch { error.value = 'Не удалось загрузить профиль. Проверьте соединение и повторите.' }
  finally { loading.value = false }
}
async function save() {
  if (saving.value) return
  if (!username.value.trim()) { error.value = 'Введите имя пользователя.'; return }
  const changingCredentials = email.value.trim() !== savedEmail.value || !!password.value
  if (changingCredentials && !currentPassword.value) { error.value = 'Для изменения почты или пароля введите текущий пароль.'; return }
  saving.value = true
  error.value = ''
  success.value = ''
  try {
    const user = await api.request(apiEndpoints.users.update, { body: {
      username: username.value.trim(), description: description.value, email: email.value.trim(),
      ...(password.value ? { password: password.value } : {}),
      ...(changingCredentials ? { currentPassword: currentPassword.value } : {}),
    } })
    username.value = user.username
    description.value = user.description
    email.value = user.email
    savedEmail.value = user.email
    password.value = ''
    currentPassword.value = ''
    success.value = 'Изменения профиля сохранены.'
    try { await session.getSession() } catch { success.value += ' Обновите страницу, чтобы увидеть новое имя в шапке.' }
  } catch (failure) { error.value = (failure as { data?: { message?: string } }).data?.message || 'Не удалось сохранить профиль. Проверьте данные и повторите.' }
  finally { saving.value = false }
}
onMounted(load)
</script>

<template>
  <div><AppHeader hide-collections /><main class="mx-auto max-w-3xl px-4 py-8">
    <NuxtLink to="/" class="inline-block min-h-11 text-link underline">Рабочее пространство</NuxtLink>
    <h1 class="mt-4 text-3xl font-semibold">Настройки профиля</h1>
    <p v-if="loading" class="mt-4 text-muted" role="status">Загружаем профиль…</p>
    <p v-if="error" class="mt-4 text-danger" role="alert">{{ error }} <button v-if="!loading && !savedEmail" type="button" class="min-h-11 text-link underline" @click="load">Повторить</button></p>
    <p v-if="success" class="mt-4 text-link" role="status">{{ success }}</p>
    <form v-if="!loading && savedEmail" class="mt-6 space-y-5 rounded-control bg-surface p-5" @submit.prevent="save">
      <label class="block">Имя пользователя<input v-model="username" required maxlength="100" autocomplete="nickname" :disabled="saving" class="mt-2 block min-h-11 w-full rounded-control border border-divider bg-canvas px-3 focus-visible:outline focus-visible:outline-2 focus-visible:outline-focus"></label>
      <label class="block">О себе<textarea v-model="description" maxlength="2000" rows="4" :disabled="saving" class="mt-2 block w-full rounded-control border border-divider bg-canvas p-3 focus-visible:outline focus-visible:outline-2 focus-visible:outline-focus" placeholder="Расскажите немного о себе" /><span class="text-sm text-muted">{{ description.length }} / 2000</span></label>
      <label class="block">Почта<input v-model="email" required maxlength="254" type="email" autocomplete="email" :disabled="saving" class="mt-2 block min-h-11 w-full rounded-control border border-divider bg-canvas px-3 focus-visible:outline focus-visible:outline-2 focus-visible:outline-focus"></label>
      <label class="block">Новый пароль <span class="text-sm text-muted">— оставьте пустым, если не меняете</span><input v-model="password" type="password" minlength="8" maxlength="72" autocomplete="new-password" :disabled="saving" class="mt-2 block min-h-11 w-full rounded-control border border-divider bg-canvas px-3 focus-visible:outline focus-visible:outline-2 focus-visible:outline-focus"></label>
      <label class="block">Текущий пароль <span class="text-sm text-muted">— нужен для смены почты или пароля</span><input v-model="currentPassword" type="password" autocomplete="current-password" :disabled="saving" class="mt-2 block min-h-11 w-full rounded-control border border-divider bg-canvas px-3 focus-visible:outline focus-visible:outline-2 focus-visible:outline-focus"></label>
      <button type="submit" :disabled="saving" class="min-h-11 rounded-control bg-brand-primary px-4 font-semibold focus-visible:outline focus-visible:outline-2 focus-visible:outline-focus disabled:opacity-50">{{ saving ? 'Сохраняем…' : 'Сохранить изменения' }}</button>
    </form>
  </main></div>
</template>
