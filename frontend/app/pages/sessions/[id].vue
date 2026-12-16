<script setup lang="ts">
import AppHeader from '~/components/workspace/AppHeader.vue'
import LobbyPlayers from '~/components/lobby/LobbyPlayers.vue'
import AutoAdvanceSettings from '~/components/lobby/AutoAdvanceSettings.vue'
import GamePanel from '~/components/lobby/GamePanel.vue'
import { useApi } from '~/composables/api/useApi'
import { apiEndpoints } from '~/utils/apiEndpoints'
import type { HostLobbySession, LobbyPlayer, GameView } from '~/utils/apiEndpoints'
import auth from '~/middleware/auth/auth'

definePageMeta({ middleware: auth })
useHead({ title: '67 Cards — Лобби ведущего' })
const route = useRoute()
// The display is a nested Nuxt route; render it without the host controls.
const isDisplay = computed(() => route.path.replace(/\/+$/, '').endsWith('/display'))
const config = useRuntimeConfig()
const api = useApi()
const session = ref<HostLobbySession>()
const error = ref('')
const loading = ref(true)
const game = ref<GameView>()
const starting = ref(false)
const closing = ref(false)
const confirmClose = ref(false)
const removing = ref(false)
const notice = ref('')
const removalError = ref('')
const closeError = ref('')
let timer: ReturnType<typeof setTimeout> | undefined
let generation = 0
const inviteUrl = computed(() => {
  if (!session.value || !import.meta.client) return ''
  const url = new URL(`${config.app.baseURL}join`, window.location.origin)
  url.searchParams.set('code', session.value.code)
  url.searchParams.set('inviteId', session.value.inviteId)
  return url.toString()
})
function pollInterval() {
  return session.value?.status === 'RUNNING' ? 1000 : 3000
}
async function poll() {
  const current = ++generation
  const id = String(route.params.id)
  try {
    // During play the game endpoint already carries the session status, so the lobby snapshot is skipped.
    if (session.value && (session.value.status === 'RUNNING' || session.value.status === 'FINISHED')) {
      const state = await api.request(apiEndpoints.sessions.game(id))
      if (current !== generation) return
      game.value = state
      session.value = { ...session.value, status: state.status }
    } else {
      const result = await api.request(apiEndpoints.sessions.get(id))
      if (current !== generation) return
      session.value = result
      if (result.status === 'RUNNING' || result.status === 'FINISHED') {
        const state = await api.request(apiEndpoints.sessions.game(id))
        if (current !== generation) return
        game.value = state
      } else game.value = undefined
    }
    error.value = ''
  } catch {
    if (current !== generation) return
    error.value = 'Не удалось обновить лобби. Проверьте соединение и права доступа; показанные данные могут устареть.'
  } finally {
    if (current === generation) { loading.value = false; if (session.value?.status !== 'CLOSED') timer = setTimeout(poll, pollInterval()) }
  }
}
async function startGame() {
  if (!session.value || starting.value) return
  starting.value = true
  const current = ++generation
  clearTimeout(timer)
  try {
    const result = await api.request(apiEndpoints.sessions.start(session.value.id))
    if (current !== generation) return
    game.value = result
    session.value = { ...session.value, status: result.status }
    error.value = ''
  } catch (failure) { if (current === generation) error.value = (failure as { data?: { message?: string } }).data?.message || 'Не удалось начать игру. Повторите попытку.' }
  finally { starting.value = false; if (current === generation) timer = setTimeout(poll, pollInterval()) }
}
function updateGame(state: GameView) {
  generation++
  clearTimeout(timer)
  game.value = state
  if (session.value) session.value = { ...session.value, status: state.status }
  timer = setTimeout(poll, pollInterval())
}
async function closeLobby() {
  if (!session.value || closing.value) return
  closing.value = true
  closeError.value = ''
  const current = ++generation
  clearTimeout(timer)
  try { const result = await api.request(apiEndpoints.sessions.close(session.value.id)); if (current === generation) { session.value = result; error.value = ''; confirmClose.value = false } }
  catch { if (current === generation) { closeError.value = 'Не удалось подтвердить закрытие. Повторите запрос или обновите страницу.'; void poll() } }
  finally { closing.value = false }
}
async function kickPlayer(player: LobbyPlayer) {
  if (!session.value || removing.value) return
  removing.value = true
  removalError.value = ''
  const current = ++generation
  clearTimeout(timer)
  try {
    const name = player.name
    const result = await api.request(apiEndpoints.sessions.kick(session.value.id, player.id))
    if (current !== generation) return
    session.value = result
    notice.value = `Игрок «${name}» удалён из лобби.`
    error.value = ''
  } catch { if (current === generation) removalError.value = 'Не удалось подтвердить удаление игрока. Повторите попытку.' }
  finally { removing.value = false; if (current === generation) void poll() }
}
onMounted(() => watch([() => route.params.id, isDisplay], ([, display]) => { generation++; clearTimeout(timer); session.value = undefined; game.value = undefined; loading.value = !display; if (!display) void poll() }, { immediate: true }))
onBeforeUnmount(() => { generation++; clearTimeout(timer) })
</script>

<template>
  <NuxtPage v-if="isDisplay" />
  <div v-else><AppHeader hide-collections /><main class="mx-auto max-w-3xl px-4 py-8">
    <NuxtLink to="/" class="inline-block min-h-11 text-link underline">Рабочее пространство</NuxtLink>
    <h1 class="mt-4 text-3xl font-semibold">Лобби ведущего</h1>
    <NuxtLink v-if="session" :to="`/sessions/${session.id}/display`" target="_blank" class="mt-3 inline-block min-h-11 text-link underline">Открыть экран для трансляции</NuxtLink>
    <p v-if="loading" role="status" class="mt-4 text-muted">Загружаем лобби…</p>
    <p v-if="error" role="alert" class="mt-4 text-danger">{{ error }}</p>
    <p v-if="closeError" role="alert" class="mt-4 text-danger">{{ closeError }}</p>
    <template v-if="session">
      <section v-if="session.status === 'LOBBY'" class="my-6 rounded-control bg-surface p-5">
        <p>Код для входа</p><p class="my-2 break-all text-4xl font-semibold tracking-widest">{{ session.code }}</p>
        <p class="mt-4 text-sm text-muted">Ссылка для игроков:</p><a :href="inviteUrl" class="block break-all text-link underline">{{ inviteUrl }}</a>
        <p class="mt-3 text-sm text-muted">Отправьте ссылку или попросите игроков открыть страницу входа и ввести код.</p>
      </section>
      <p v-else-if="session.status === 'CLOSED' || session.status === 'EXPIRED'" class="my-6 text-warning" role="status">{{ session.status === 'CLOSED' ? 'Сессия закрыта ведущим.' : 'Срок действия лобби истёк.' }}</p>
      <LobbyPlayers v-if="session.status === 'LOBBY'" :players="session.players" :can-remove="true" :busy="removing || closing" @remove="kickPlayer" />
      <AutoAdvanceSettings v-if="session.status === 'LOBBY' || session.status === 'RUNNING'" :session-id="session.id" />
      <GamePanel v-if="game && (session.status === 'RUNNING' || session.status === 'FINISHED')" :session-id="session.id" :game="game" :disconnected="!!error" host @updated="updateGame" />
      <p v-if="notice" class="mt-3 text-muted" role="status">{{ notice }}</p>
      <p v-if="removalError" class="mt-3 text-danger" role="alert">{{ removalError }}</p>
      <button v-if="session.status === 'LOBBY'" type="button" class="mt-4 min-h-11 rounded-control bg-brand-primary px-4 font-semibold disabled:opacity-50" :disabled="starting || !!error || session.players.length === 0" @click="startGame">{{ starting ? 'Запускаем…' : 'Начать игру' }}</button>
      <div v-if="session.status === 'LOBBY' || session.status === 'RUNNING'" class="mt-6">
        <button v-if="!confirmClose" type="button" class="min-h-11 rounded-control border border-danger px-4 text-danger focus-visible:outline focus-visible:outline-2 focus-visible:outline-focus" @click="confirmClose = true">{{ session.status === 'RUNNING' ? 'Завершить сессию досрочно' : 'Закрыть лобби' }}</button>
        <div v-else class="rounded-control border border-danger p-4" role="group" aria-label="Подтверждение закрытия лобби">
          <p>Закрыть сессию? Все игроки потеряют доступ, а приглашение перестанет действовать. Отменить закрытие нельзя.</p>
          <button type="button" :disabled="closing" class="mr-3 min-h-11 text-danger underline disabled:opacity-50" @click="closeLobby">{{ closing ? 'Закрываем…' : 'Да, закрыть лобби' }}</button>
          <button type="button" :disabled="closing" class="min-h-11 text-link underline" @click="confirmClose = false">Отмена</button>
        </div>
      </div>
    </template>
  </main></div>
</template>
