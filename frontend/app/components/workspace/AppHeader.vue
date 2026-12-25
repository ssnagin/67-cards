<script setup lang="ts">
import AppIcon from '~/components/base/AppIcon.vue'
import useAppAuth from '~/composables/auth/useAppAuth'

// Шапка приложения. workspace — рабочие вкладки «Мои карточки» / «Мои игры» и меню пользователя;
// minimal — только логотип (вход, регистрация).
withDefaults(defineProps<{ variant?: 'workspace' | 'minimal'; hideCollections?: boolean }>(), {
  variant: 'workspace',
})

const route = useRoute()
const { user, logout } = useAppAuth()
const menuOpen = ref(false)
const pending = ref(false)
const menuRoot = ref<HTMLElement | null>(null)

const initials = computed(() => {
  const name = user.value?.username ?? ''
  const clean = name.trim()
  if (!clean) return '?'
  return clean.slice(0, 2).toUpperCase()
})

const tabs = [
  { to: '/cards', label: 'Мои карточки', short: 'Карточки', icon: 'cards' as const, match: ['/cards', '/decks'] },
  { to: '/games', label: 'Мои игры', short: 'Игры', icon: 'play' as const, match: ['/games', '/sessions'] },
]
function isActive(tab: typeof tabs[number]) {
  return tab.match.some(prefix => route.path === prefix || route.path.startsWith(`${prefix}/`))
}

function onDocumentClick(event: MouseEvent) {
  if (!menuOpen.value) return
  if (menuRoot.value && !menuRoot.value.contains(event.target as Node)) menuOpen.value = false
}
function onKeydown(event: KeyboardEvent) {
  if (event.key === 'Escape') menuOpen.value = false
}
onMounted(() => {
  document.addEventListener('click', onDocumentClick)
  document.addEventListener('keydown', onKeydown)
})
onBeforeUnmount(() => {
  document.removeEventListener('click', onDocumentClick)
  document.removeEventListener('keydown', onKeydown)
})

async function signOut() {
  if (pending.value) return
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
  <header class="sticky top-0 z-40 border-b-2 border-divider bg-surface/95 backdrop-blur supports-[backdrop-filter]:bg-surface/85">
    <div
      class="mx-auto flex w-full max-w-[1312px] flex-wrap items-center gap-x-6 gap-y-2 px-4 py-3 sm:px-8 lg:px-16"
      :class="variant === 'minimal' ? 'min-h-[72px]' : ''"
    >
      <BrandLogo />

      <template v-if="variant === 'workspace'">
        <nav aria-label="Рабочие разделы" class="order-3 w-full sm:order-none sm:ml-4 sm:w-auto">
          <div class="relative grid grid-cols-2 rounded-full border-2 border-navy-600/15 bg-raised/70 p-1">
            <span
              v-if="tabs.some(isActive)"
              aria-hidden="true"
              class="pointer-events-none absolute bottom-1 left-1 top-1 w-[calc((100%-0.5rem)/2)] rounded-full bg-navy-600 shadow-retro-sm transition-transform duration-[220ms] ease-out motion-reduce:transition-none"
              :class="{ 'translate-x-full': isActive(tabs[1]!) }"
            />
            <NuxtLink
              v-for="tab in tabs"
              :key="tab.to"
              :to="tab.to"
              class="relative z-10 inline-flex min-h-11 items-center justify-center gap-2 whitespace-nowrap rounded-full px-3 text-[13px] font-bold leading-none transition-colors duration-150 focus-visible:outline focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-focus sm:px-4 sm:text-sm"
              :class="isActive(tab) ? 'text-peach-100' : 'text-content'"
              :aria-current="isActive(tab) ? 'page' : undefined"
            >
              <AppIcon :name="tab.icon" :size="16" />
              <span class="sm:hidden">{{ tab.short }}</span>
              <span class="hidden sm:inline">{{ tab.label }}</span>
            </NuxtLink>
          </div>
        </nav>

        <div ref="menuRoot" class="relative ml-auto">
          <button
            type="button"
            class="inline-flex min-h-12 items-center gap-2.5 rounded-full border-2 border-transparent bg-surface py-1 pl-1.5 pr-2.5 text-content transition-all duration-150 hover:border-divider hover:bg-raised focus-visible:outline focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-focus"
            :aria-expanded="menuOpen"
            aria-haspopup="menu"
            aria-label="Меню пользователя"
            @click="menuOpen = !menuOpen"
          >
            <span class="grid h-9 w-9 place-items-center rounded-full bg-navy-600 text-[13px] font-bold text-peach-100">{{ initials }}</span>
            <span class="hidden max-w-[120px] truncate text-[15px] font-semibold sm:block">{{ user?.username ?? 'Профиль' }}</span>
            <AppIcon name="chevron-down" :size="18" class="text-muted transition-transform" :class="menuOpen ? 'rotate-180' : ''" />
          </button>

          <div
            v-if="menuOpen"
            role="menu"
            class="absolute right-0 top-[56px] z-50 w-64 animate-pop-in rounded-card border-2 border-divider bg-surface p-1.5 shadow-retro-lg"
          >
            <div class="border-b border-divider px-3 pb-2.5 pt-2">
              <p class="truncate text-sm font-bold text-content">{{ user?.username }}</p>
              <p class="truncate text-[13px] text-muted">{{ user?.email }}</p>
            </div>
            <NuxtLink to="/user/profile" role="menuitem" class="mt-1 flex min-h-11 items-center gap-2.5 rounded-control px-3 py-2 text-sm font-semibold text-content transition-colors hover:bg-raised focus-visible:outline focus-visible:outline-2 focus-visible:outline-focus" @click="menuOpen = false">
              <AppIcon name="settings" :size="18" class="text-teal-600" />
              Настройки профиля
            </NuxtLink>
            <button
              type="button"
              role="menuitem"
              class="flex min-h-11 w-full items-center gap-2.5 rounded-control px-3 py-2 text-left text-sm font-semibold text-content transition-colors hover:bg-raised focus-visible:outline focus-visible:outline-2 focus-visible:outline-focus"
              :disabled="pending"
              @click="signOut"
            >
              <AppIcon name="logout" :size="18" class="text-brand-primary" />
              {{ pending ? 'Выходим…' : 'Выйти' }}
            </button>
          </div>
        </div>
      </template>
    </div>
  </header>
</template>
