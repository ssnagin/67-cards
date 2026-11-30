<script setup lang="ts">
import AppIcon from '~/components/base/AppIcon.vue'
import useAppAuth from '~/composables/auth/useAppAuth'

const props = defineProps<{ title: string; status: string; help: boolean; training: boolean; disabled: boolean; editable: boolean }>()
const emit = defineEmits<{ back: []; help: []; preview: []; answer: []; 'table-front': []; 'table-back': []; retry: [] }>()
const { user, logout } = useAppAuth()
const menuOpen = ref(false)
const pending = ref(false)
const initials = computed(() => user.value?.username?.trim().slice(0, 2).toUpperCase() || '?')
// Подсказка и доступное имя сохраняют текст состояния при показе одной иконки.
const statusIcon = computed(() => props.status.includes('Не удалось') ? 'warning' : props.status.includes('Сохранено') ? 'check' : 'sync')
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
  <div class="min-h-dvh md:flex">
    <aside class="shrink-0 border-b border-divider bg-surface p-5 md:min-h-dvh md:w-56 md:border-b-0 md:border-r" aria-label="Навигация">
      <BrandLogo />
      <button type="button" class="mt-4 inline-flex min-h-11 max-w-full items-center gap-2 text-link focus-visible:outline focus-visible:outline-2 focus-visible:outline-focus" @click="emit('back')"><AppIcon name="arrow-left" :size="20" /><span>Вернуться</span></button>
    </aside>
    <div class="min-w-0 flex-1">
      <header class="flex min-h-[72px] flex-wrap items-center gap-1 border-b border-divider bg-surface px-6 py-2" aria-label="Инструменты редактора">
        <template v-if="!training">
          <button type="button" :disabled="disabled || !editable" aria-label="Добавить ответ" title="Добавить ответ" class="grid h-11 w-11 place-items-center rounded-control text-content hover:bg-raised focus-visible:outline focus-visible:outline-2 focus-visible:outline-focus disabled:opacity-50" @mousedown.prevent @click="emit('answer')"><AppIcon name="plus" :size="20" /></button>
          <button type="button" :disabled="disabled || !editable" aria-label="Таблица вопроса" title="Таблица вопроса" class="grid h-11 w-11 place-items-center rounded-control text-content hover:bg-raised focus-visible:outline focus-visible:outline-2 focus-visible:outline-focus disabled:opacity-50" @mousedown.prevent @click="emit('table-front')"><span class="relative"><AppIcon name="table" :size="20" /><span class="absolute -bottom-1 -right-2 text-xs font-bold">В</span></span></button>
          <button type="button" :disabled="disabled || !editable" aria-label="Таблица ответа" title="Таблица ответа" class="grid h-11 w-11 place-items-center rounded-control text-content hover:bg-raised focus-visible:outline focus-visible:outline-2 focus-visible:outline-focus disabled:opacity-50" @mousedown.prevent @click="emit('table-back')"><span class="relative"><AppIcon name="table" :size="20" /><span class="absolute -bottom-1 -right-2 text-xs font-bold">О</span></span></button>
        </template>
        <button type="button" aria-label="Управление редактором" title="Управление редактором" :aria-expanded="help" class="grid h-11 w-11 place-items-center rounded-control text-muted hover:bg-raised focus-visible:outline focus-visible:outline-2 focus-visible:outline-focus" @click="emit('help')"><AppIcon name="help" :size="20" /></button>
        <button type="button" :disabled="disabled && !training" :aria-label="training ? 'К редактору' : 'Предпросмотр'" :title="training ? 'К редактору' : 'Предпросмотр'" class="grid h-11 w-11 place-items-center rounded-control text-link hover:bg-raised focus-visible:outline focus-visible:outline-2 focus-visible:outline-focus disabled:opacity-50" @click="emit('preview')"><AppIcon :name="training ? 'pen' : 'eye'" :size="20" /></button>
        <button v-if="status.includes('Не удалось')" type="button" :aria-label="`${status}. Повторить`" :title="`${status}. Повторить`" class="grid h-11 w-11 place-items-center text-danger focus-visible:outline focus-visible:outline-2 focus-visible:outline-focus" @click="emit('retry')"><AppIcon name="warning" :size="16" /></button>
        <span v-else-if="status" role="status" :aria-label="status" :title="status" class="grid h-11 w-11 place-items-center text-muted"><AppIcon :name="statusIcon" :size="16" /></span>
        <div class="relative ml-auto">
          <button type="button" class="inline-flex min-h-12 items-center gap-2 rounded-control bg-raised px-2 text-content hover:brightness-110 focus-visible:outline focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-focus" :aria-expanded="menuOpen" aria-haspopup="menu" aria-label="Меню аккаунта" @click="menuOpen = !menuOpen" @keydown.esc="menuOpen = false"><span class="grid h-[34px] w-[34px] place-items-center rounded-full bg-blue text-[13px] font-bold text-canvas">{{ initials }}</span><span class="max-w-[83px] truncate text-[16px] font-medium">{{ user?.username ?? '…' }}</span><AppIcon name="chevron-down" :size="20" class="text-muted" /></button>
          <div v-if="menuOpen" role="menu" class="absolute right-0 top-[52px] z-30 w-56 rounded-control border border-divider bg-raised py-1 shadow-lg" @keydown.esc="menuOpen = false">
            <div class="border-b border-divider px-4 py-2"><p class="truncate text-[14px] font-medium text-content">{{ user?.username }}</p><p class="truncate text-[13px] text-muted">{{ user?.email }}</p></div>
            <button type="button" role="menuitem" :disabled="pending || status !== 'Сохранено'" class="flex w-full items-center gap-2.5 px-4 py-2.5 text-left text-[14px] text-content hover:bg-surface focus-visible:outline focus-visible:outline-2 focus-visible:outline-focus disabled:opacity-50" @click="signOut"><AppIcon name="logout" :size="20" class="text-muted" />{{ pending ? 'Выход…' : 'Выйти' }}</button><p v-if="status !== 'Сохранено'" class="px-4 py-2 text-xs text-muted">Дождитесь сохранения изменений.</p>
          </div>
        </div>
      </header>
      <slot />
    </div>
  </div>
</template>
