<script setup lang="ts">
import AppHeader from '~/components/workspace/AppHeader.vue'
import LobbyPlayers from '~/components/lobby/LobbyPlayers.vue'
import { useApi } from '~/composables/api/useApi'
import { apiEndpoints } from '~/utils/apiEndpoints'
import type { HostLobbySession } from '~/utils/apiEndpoints'
import auth from '~/middleware/auth/auth'

definePageMeta({ middleware: auth })
useHead({ title: '67 Cards — Лобби ведущего' })
const route = useRoute()
const config = useRuntimeConfig()
const api = useApi()
const session = ref<HostLobbySession>()
const error = ref('')
const loading = ref(true)
let timer: ReturnType<typeof setTimeout> | undefined
let generation = 0
const inviteUrl = computed(() => {
  if (!session.value || !import.meta.client) return ''
  const url = new URL(`${config.app.baseURL}join`, window.location.origin)
  url.searchParams.set('code', session.value.code)
  url.searchParams.set('inviteId', session.value.inviteId)
  return url.toString()
})
async function poll() {
  const current = ++generation
  const id = String(route.params.id)
  try {
    const result = await api.request(apiEndpoints.sessions.get(id))
    if (current !== generation) return
    session.value = result
    error.value = ''
  } catch {
    if (current !== generation) return
    error.value = 'Не удалось обновить лобби. Проверьте соединение и права доступа; показанные данные могут устареть.'
  } finally {
    if (current === generation) { loading.value = false; timer = setTimeout(poll, 3000) }
  }
}
onMounted(() => watch(() => route.params.id, () => { generation++; clearTimeout(timer); session.value = undefined; loading.value = true; void poll() }, { immediate: true }))
onBeforeUnmount(() => { generation++; clearTimeout(timer) })
</script>

<template>
  <div><AppHeader hide-collections /><main class="mx-auto max-w-3xl px-4 py-8">
    <NuxtLink to="/" class="inline-block min-h-11 text-link underline">Рабочее пространство</NuxtLink>
    <h1 class="mt-4 text-3xl font-semibold">Лобби ведущего</h1>
    <p v-if="loading" role="status" class="mt-4 text-muted">Загружаем лобби…</p>
    <p v-if="error" role="alert" class="mt-4 text-danger">{{ error }}</p>
    <template v-if="session">
      <section v-if="session.status === 'LOBBY'" class="my-6 rounded-control bg-surface p-5">
        <p>Код для входа</p><p class="my-2 break-all text-4xl font-semibold tracking-widest">{{ session.code }}</p>
        <p class="mt-4 text-sm text-muted">Ссылка для игроков:</p><a :href="inviteUrl" class="block break-all text-link underline">{{ inviteUrl }}</a>
        <p class="mt-3 text-sm text-muted">Отправьте ссылку или попросите игроков открыть страницу входа и ввести код.</p>
      </section>
      <p v-else class="my-6 text-warning" role="status">Срок действия лобби истёк. Откройте новое лобби из опубликованной игры.</p>
      <LobbyPlayers :players="session.players" />
      <p class="mt-4 text-muted" role="status">Статус: {{ session.status }}. Запуск игры пока недоступен.</p>
    </template>
  </main></div>
</template>
