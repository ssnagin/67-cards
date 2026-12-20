<script setup lang="ts">
import AppIcon from '~/components/base/AppIcon.vue'
import useAppAuth from '~/composables/auth/useAppAuth'

const props = defineProps<{ title: string; status: string; training: boolean; previewLabel?: string; disabled: boolean }>()
const emit = defineEmits<{ back: []; preview: []; retry: [] }>()
const { user, logout } = useAppAuth()
const menuOpen = ref(false)
const pending = ref(false)
const initials = computed(() => user.value?.username?.trim().slice(0, 2).toUpperCase() || '?')
// Подсказка и доступное имя сохраняют текст состояния при показе одной иконки.
const statusIcon = computed(() => props.status.includes('Не удалось') ? 'warning' : props.status.includes('Сохранено') ? 'check' : 'sync')
const statusTone = computed(() => props.status.includes('Не удалось') ? 'error' : props.status.includes('Сохранено') ? 'saved' : 'pending')
const previewText = computed(() => props.training ? 'К редактору' : (props.previewLabel ?? 'Тренировка'))
async function signOut() {
  if (pending.value || props.status !== 'Сохранено') return
  pending.value = true
  try {
    await logout()
    await navigateTo('/auth/login', { replace: true })
  } finally {
    pending.value = false
  }
}
</script>

<template>
  <div class="min-h-dvh">
    <!-- Шапка редактора в общем стиле рабочего пространства. -->
    <header class="sticky top-0 z-40 border-b-2 border-divider bg-surface" aria-label="Инструменты редактора">
      <div class="mx-auto flex w-full max-w-[1312px] flex-wrap items-center gap-2 px-4 py-3 sm:px-8 lg:px-16">
        <BrandLogo />
        <button type="button" class="btn-ghost !px-2.5" @click="emit('back')">
          <AppIcon name="arrow-left" :size="18" />
          <span class="hidden sm:inline">Мои карточки</span>
          <span class="sm:hidden">Назад</span>
        </button>

        <div class="ml-auto flex items-center gap-2 md:order-3 md:ml-0">
          <div class="relative">
            <button
              type="button"
              class="inline-flex min-h-11 items-center gap-2 rounded-full border-2 border-transparent bg-surface py-1 pl-1 pr-2 text-content transition-all duration-150 hover:border-divider hover:bg-raised focus-visible:outline focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-focus"
              :aria-expanded="menuOpen"
              aria-haspopup="menu"
              aria-label="Меню аккаунта"
              @click="menuOpen = !menuOpen"
              @keydown.esc="menuOpen = false"
            >
              <span class="grid h-9 w-9 place-items-center rounded-full bg-navy-600 text-[13px] font-bold text-peach-100">{{ initials }}</span>
              <span class="hidden max-w-[110px] truncate text-sm font-semibold lg:block">{{ user?.username ?? '…' }}</span>
              <AppIcon name="chevron-down" :size="16" class="text-muted transition-transform" :class="menuOpen ? 'rotate-180' : ''" />
            </button>
            <div
              v-if="menuOpen"
              role="menu"
              class="absolute right-0 top-[52px] z-50 w-60 animate-pop-in rounded-card border-2 border-divider bg-surface p-1.5 shadow-retro-lg"
              @keydown.esc="menuOpen = false"
            >
              <div class="border-b border-divider px-3 pb-2.5 pt-2">
                <p class="truncate text-sm font-bold text-content">{{ user?.username }}</p>
                <p class="truncate text-[13px] text-muted">{{ user?.email }}</p>
              </div>
              <NuxtLink
                to="/user/profile"
                role="menuitem"
                class="mt-1 flex min-h-11 items-center gap-2.5 rounded-control px-3 py-2 text-sm font-semibold text-content transition-colors hover:bg-raised focus-visible:outline focus-visible:outline-2 focus-visible:outline-focus"
                @click="menuOpen = false"
              >
                <AppIcon name="settings" :size="18" class="text-teal-600" />
                Настройки профиля
              </NuxtLink>
              <button
                type="button"
                role="menuitem"
                :disabled="pending || status !== 'Сохранено'"
                class="flex min-h-11 w-full items-center gap-2.5 rounded-control px-3 py-2 text-left text-sm font-semibold text-content transition-colors hover:bg-raised focus-visible:outline focus-visible:outline-2 focus-visible:outline-focus disabled:cursor-not-allowed disabled:opacity-50"
                @click="signOut"
              >
                <AppIcon name="logout" :size="18" class="text-brand-primary" />
                {{ pending ? 'Выход…' : 'Выйти' }}
              </button>
              <p v-if="status !== 'Сохранено'" class="px-3 pb-2 pt-1 text-xs leading-4 text-muted">Дождитесь сохранения изменений.</p>
            </div>
          </div>
        </div>

        <div class="order-3 flex w-full flex-wrap items-center gap-2 md:order-2 md:ml-auto md:w-auto">
          <slot name="tools" />

          <button
            v-if="status.includes('Не удалось')"
            type="button"
            class="badge min-h-9 border-danger bg-red-50 text-danger hover:bg-red-100"
            :aria-label="`${status}. Повторить`"
            :title="`${status}. Повторить`"
            @click="emit('retry')"
          >
            <AppIcon name="warning" :size="14" /> {{ status }} · Повторить
          </button>
          <span
            v-else-if="status"
            role="status"
            class="inline-flex min-h-9 items-center gap-1.5 text-xs font-semibold"
            :class="statusTone === 'saved' ? 'text-muted' : 'text-orange-800'"
          >
            <AppIcon :name="statusIcon" :size="14" /> {{ status }}
          </span>

          <button
            type="button"
            :disabled="disabled && !training"
            :aria-label="previewText"
            :title="previewText"
            class="btn-secondary !px-3"
            @click="emit('preview')"
          >
            <AppIcon :name="training ? 'pen' : 'eye'" :size="18" />
            <span class="whitespace-nowrap">{{ previewText }}</span>
          </button>
        </div>
      </div>
    </header>

    <div class="mx-auto flex w-full max-w-[1312px] flex-col px-4 sm:px-8 md:flex-row md:gap-6 lg:px-16">
      <aside
        v-if="$slots.sidebar"
        class="shrink-0 border-b border-divider py-5 md:w-56 md:border-b-0 md:border-r md:py-8 md:pr-5"
        aria-label="Навигация"
      >
        <slot name="sidebar" />
      </aside>
      <div class="min-w-0 flex-1">
        <slot />
      </div>
    </div>
  </div>
</template>
