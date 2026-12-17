<script setup lang="ts">
import AppIcon from '~/components/base/AppIcon.vue'
import BaseInput from '~/components/base/BaseInput.vue'
import useAppAuth, { SessionConfirmationError } from '~/composables/auth/useAppAuth'

// Форма входа/регистрации в светлой ретро-теме: карточка 460 px, крупный display-заголовок,
// поля 48 px, понятные сообщения об ошибках и статусах.
const props = defineProps<{ mode: 'login' | 'register' }>()

const route = useRoute()
const auth = useAppAuth()
const sessionExpired = computed(() => route.query.expired === '1')
const email = ref('')
const username = ref('')
const password = ref('')
const showPassword = ref(false)
const pending = ref(false)
const error = ref('')
const notice = ref('')
const registered = ref(false)
const isRegistration = computed(() => props.mode === 'register')

// Извлекаем человекочитаемое сообщение из ошибки $fetch / NuxtAuth:
// она приходит как { statusCode, data: { message } } либо { statusMessage }.
function errorMessage(failure: unknown): string {
  if (failure instanceof SessionConfirmationError) return failure.message
  if (typeof failure === 'string') return failure
  const f = failure as { data?: { message?: string }; statusMessage?: string; message?: string }
  if (f?.data?.message) return f.data.message
  if (f?.statusMessage) return f.statusMessage
  if (f?.message) return f.message
  return 'Не удалось выполнить действие. Попробуйте ещё раз.'
}

async function submit() {
  if (pending.value) return
  error.value = ''
  notice.value = ''
  if (isRegistration.value && !registered.value && !username.value.trim()) {
    error.value = 'Укажите имя пользователя.'
    return
  }
  pending.value = true
  try {
    if (isRegistration.value && !registered.value) {
      await auth.register({ username: username.value.trim(), email: email.value.trim(), password: password.value })
      // Если последующий вход временно недоступен, повторяем только его, не регистрацию.
      registered.value = true
      notice.value = 'Аккаунт создан. Выполняем вход…'
    }
    await auth.login({ email: email.value.trim(), password: password.value })
    password.value = ''
    await navigateTo('/', { replace: true })
  } catch (failure) {
    error.value = errorMessage(failure)
  } finally {
    pending.value = false
  }
}
</script>

<template>
  <main class="grid min-h-[calc(100dvh-72px)] place-items-center px-4 py-8 sm:px-6 sm:py-12">
    <section class="w-full max-w-[460px] animate-fade-up" aria-labelledby="auth-title">
      <div class="retro-panel !p-6 !shadow-retro-lg sm:!p-8">
        <p class="eyebrow">{{ isRegistration ? 'Новый аккаунт' : 'Личный кабинет' }}</p>
        <h1 id="auth-title" class="heading-display mt-1 text-3xl leading-tight sm:text-[34px]">
          {{ isRegistration ? 'Регистрация' : 'Вход' }}
        </h1>
        <p class="mt-2 text-sm leading-6 text-muted">
          {{ isRegistration ? 'Создайте аккаунт, чтобы собирать коллекции карточек и проводить игры.' : 'Войдите, чтобы открыть свои коллекции карточек и игры.' }}
        </p>

        <div v-if="sessionExpired && !error && !notice" class="mt-5 flex items-start gap-2.5 rounded-control border-2 border-orange-300 bg-orange-50 px-3.5 py-3 text-sm font-medium leading-5 text-orange-800" role="status">
          <span class="grid h-5 w-5 shrink-0 place-items-center rounded-full border border-current text-[11px] font-bold" aria-hidden="true">!</span>
          <span class="min-w-0 break-words">Сессия истекла. Войдите снова, чтобы продолжить работу.</span>
        </div>

        <form class="mt-6" :aria-busy="pending" @submit.prevent="submit">
          <fieldset class="min-w-0 disabled:opacity-60" :disabled="pending">
            <div v-if="isRegistration" class="mb-5">
              <label for="auth-user-name" class="mb-1.5 block text-sm font-semibold text-content">Имя пользователя</label>
              <BaseInput id="auth-user-name" v-model="username" name="username" type="text" autocomplete="nickname" placeholder="Например, anton_s" required maxlength="100" :readonly="registered" />
            </div>

            <div class="mb-5">
              <label for="auth-email" class="mb-1.5 block text-sm font-semibold text-content">Почта</label>
              <BaseInput id="auth-email" v-model="email" name="email" type="email" autocomplete="email" placeholder="anton@example.com" required maxlength="254" :readonly="registered" />
            </div>

            <div class="mb-5">
              <label for="auth-password" class="mb-1.5 block text-sm font-semibold text-content">Пароль</label>
              <BaseInput id="auth-password" v-model="password" name="password" :type="showPassword ? 'text' : 'password'" :autocomplete="isRegistration ? 'new-password' : 'current-password'" :placeholder="isRegistration ? 'Придумайте пароль' : ''" required minlength="8" maxlength="72">
                <template #trailing>
                  <button type="button" class="icon-btn !h-10 !w-10" :aria-label="showPassword ? 'Скрыть пароль' : 'Показать пароль'" @click="showPassword = !showPassword">
                    <AppIcon name="eye" :size="20" />
                  </button>
                </template>
              </BaseInput>
              <p v-if="isRegistration" id="password-hint" class="mt-2 text-sm text-muted">От 8 до 72 символов</p>
            </div>

            <div v-if="error" class="mb-5 flex items-start gap-2.5 rounded-control border-2 border-danger bg-red-50 px-3.5 py-3 text-sm font-medium leading-5 text-danger" role="alert">
              <span class="grid h-5 w-5 shrink-0 place-items-center rounded-full border border-current text-[11px] font-bold" aria-hidden="true">!</span>
              <span class="min-w-0 break-words">{{ error }}</span>
            </div>
            <div v-if="notice" class="mb-5 flex items-start gap-2.5 rounded-control border-2 border-orange-300 bg-orange-50 px-3.5 py-3 text-sm font-medium leading-5 text-orange-800" role="status">
              <span class="grid h-5 w-5 shrink-0 place-items-center rounded-full border border-current text-[11px] font-bold" aria-hidden="true">✓</span>
              <span class="min-w-0 break-words">{{ notice }}</span>
            </div>

            <button type="submit" class="btn-primary min-h-12 w-full text-[15px]">
              {{ pending ? 'Подождите…' : isRegistration && !registered ? 'Зарегистрироваться' : 'Войти' }}
            </button>
          </fieldset>
        </form>

        <template v-if="!isRegistration">
          <div class="my-6 flex items-center gap-3" aria-hidden="true">
            <span class="h-px flex-1 bg-divider" />
            <span class="text-xs font-semibold text-muted">или</span>
            <span class="h-px flex-1 bg-divider" />
          </div>
          <p class="mb-2.5 text-sm font-semibold text-muted">Другие способы входа</p>
          <div class="mb-4 grid grid-cols-3 gap-2">
            <button v-for="provider in ['MAX', 'VK', 'Mail']" :key="provider" type="button" disabled class="min-h-11 cursor-not-allowed rounded-control border-2 border-divider bg-raised text-sm font-semibold text-muted opacity-70" :title="`${provider} — недоступно`">{{ provider }}</button>
          </div>
          <NuxtLink to="/auth/register" class="link inline-flex min-h-11 items-center text-sm">Создать аккаунт</NuxtLink>
        </template>
        <NuxtLink v-else to="/auth/login" class="link mt-2 inline-flex min-h-11 items-center text-sm">Уже есть аккаунт? Войти</NuxtLink>
      </div>
    </section>
  </main>
</template>
