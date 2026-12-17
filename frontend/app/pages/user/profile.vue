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
  <div class="min-h-dvh">
    <AppHeader />
    <main class="mx-auto w-full max-w-[960px] px-4 pb-20 pt-8 sm:px-8">
      <NuxtLink to="/cards" class="link inline-flex min-h-11 items-center text-sm">← Мои карточки</NuxtLink>

      <header class="mt-2">
        <p class="eyebrow">Профиль</p>
        <h1 class="heading-display mt-1 text-3xl leading-tight sm:text-[40px] sm:leading-[1.1]">Настройки профиля</h1>
        <p class="mt-2 max-w-2xl text-[15px] leading-6 text-muted">Имя и рассказ о себе видны другим игрокам. Почту и пароль меняйте только при необходимости — для этого понадобится текущий пароль.</p>
      </header>

      <div v-if="loading" class="retro-panel mt-8 space-y-4 !shadow-retro" role="status" aria-label="Загружаем профиль">
        <p class="text-sm font-medium text-muted">Загружаем профиль…</p>
        <div class="skeleton h-11 w-full" />
        <div class="skeleton h-24 w-full" />
        <div class="skeleton h-11 w-2/3" />
      </div>

      <div v-if="error" class="mt-6 flex flex-wrap items-start gap-3 rounded-control border-2 border-danger bg-red-50 px-4 py-3 text-sm font-medium leading-5 text-danger" role="alert">
        <span class="grid h-5 w-5 shrink-0 place-items-center rounded-full border border-current text-[11px] font-bold" aria-hidden="true">!</span>
        <span class="min-w-0 flex-1 break-words">{{ error }}</span>
        <button v-if="!loading && !savedEmail" type="button" class="btn-secondary !min-h-9 !px-3 !py-1.5" @click="load">Повторить</button>
      </div>

      <div v-if="success" class="mt-6 flex items-start gap-3 rounded-control border-2 border-sage-400 bg-sage-50 px-4 py-3 text-sm font-medium leading-5 text-sage-800" role="status">
        <span class="grid h-5 w-5 shrink-0 place-items-center rounded-full border border-current text-[11px] font-bold" aria-hidden="true">✓</span>
        <span class="min-w-0 break-words">{{ success }}</span>
      </div>

      <form v-if="!loading && savedEmail" class="mt-6 space-y-6" @submit.prevent="save">
        <section class="retro-panel" aria-labelledby="profile-main-title">
          <h2 id="profile-main-title" class="heading-display text-xl">Основное</h2>
          <p class="mt-1.5 text-sm leading-5 text-muted">Так вас увидят в списке игроков и в лобби.</p>

          <div class="mt-5 space-y-5">
            <div>
              <label for="profile-username" class="mb-1.5 block text-sm font-semibold text-content">Имя пользователя</label>
              <input id="profile-username" v-model="username" required maxlength="100" autocomplete="nickname" :disabled="saving" class="retro-field">
              <p class="mt-1.5 text-sm text-muted">До 100 символов. Можно изменить в любой момент.</p>
            </div>
            <div>
              <label for="profile-description" class="mb-1.5 block text-sm font-semibold text-content">О себе</label>
              <textarea id="profile-description" v-model="description" maxlength="2000" rows="4" :disabled="saving" class="retro-field min-h-[120px] resize-y" placeholder="Расскажите немного о себе" />
              <p class="mt-1.5 text-right text-sm tabular-nums text-muted">{{ description.length }} / 2000</p>
            </div>
          </div>
        </section>

        <section class="retro-panel" aria-labelledby="profile-security-title">
          <h2 id="profile-security-title" class="heading-display text-xl">Почта и пароль</h2>
          <p class="mt-1.5 text-sm leading-5 text-muted">Если меняете почту или пароль, подтвердите изменение текущим паролем. При сохранении почты или пароля вы остаётесь в аккаунте.</p>

          <div class="mt-5 space-y-5">
            <div>
              <label for="profile-email" class="mb-1.5 block text-sm font-semibold text-content">Почта</label>
              <input id="profile-email" v-model="email" required maxlength="254" type="email" autocomplete="email" :disabled="saving" class="retro-field">
            </div>
            <div class="grid gap-5 sm:grid-cols-2">
              <div>
                <label for="profile-password" class="mb-1.5 block text-sm font-semibold text-content">Новый пароль</label>
                <input id="profile-password" v-model="password" type="password" minlength="8" maxlength="72" autocomplete="new-password" :disabled="saving" class="retro-field" placeholder="Оставьте пустым, если не меняете">
                <p class="mt-1.5 text-sm text-muted">От 8 до 72 символов</p>
              </div>
              <div>
                <label for="profile-current-password" class="mb-1.5 block text-sm font-semibold text-content">Текущий пароль</label>
                <input id="profile-current-password" v-model="currentPassword" type="password" autocomplete="current-password" :disabled="saving" class="retro-field" placeholder="Нужен для смены почты или пароля">
                <p class="mt-1.5 text-sm text-muted">Нужен только при изменении почты или пароля</p>
              </div>
            </div>
          </div>

          <div class="mt-6 flex flex-wrap items-center gap-3 border-t-2 border-dashed border-divider pt-5">
            <button type="submit" class="btn-primary min-h-12" :disabled="saving">{{ saving ? 'Сохраняем…' : 'Сохранить изменения' }}</button>
            <p class="text-sm text-muted">Изменения вступят в силу сразу после сохранения.</p>
          </div>
        </section>
      </form>
    </main>
  </div>
</template>
