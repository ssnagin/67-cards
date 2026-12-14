<script setup lang="ts">
import LobbyPlayers from '~/components/lobby/LobbyPlayers.vue'
import GamePanel from '~/components/lobby/GamePanel.vue'
import { useApi } from '~/composables/api/useApi'
import { apiEndpoints } from '~/utils/apiEndpoints'
import type { LobbySession, GameView } from '~/utils/apiEndpoints'

definePageMeta({ layout: false })
useHead({ title: '67 Cards — Вход в игру' })
const route = useRoute()
const api = useApi()
const initialCode = typeof route.query.code === 'string' ? route.query.code : ''
const inviteId = typeof route.query.inviteId === 'string' ? route.query.inviteId : undefined
const code = ref(initialCode)
const name = ref('')
const session = ref<LobbySession>()
const game = ref<GameView>()
const token = ref('')
const error = ref('')
const pending = ref(false)
const expired = ref(false)
const pendingKey = '67cards:lobby:pending'
const sessionKey = '67cards:lobby:session'
type JoinAttempt = { code: string; name: string; inviteId?: string; joinId: string; token: string }
const attempt = ref<JoinAttempt>()
let timer: ReturnType<typeof setTimeout> | undefined
let generation = 0

function makeSecret() {
  const bytes = crypto.getRandomValues(new Uint8Array(32))
  return btoa(String.fromCharCode(...bytes)).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '')
}
function readSaved() {
  try {
    const storedAttempt = JSON.parse(sessionStorage.getItem(pendingKey) ?? 'null') as JoinAttempt | null
    if (storedAttempt && typeof storedAttempt.code === 'string' && typeof storedAttempt.name === 'string' && typeof storedAttempt.joinId === 'string' && typeof storedAttempt.token === 'string') {
      attempt.value = storedAttempt
      code.value = storedAttempt.code
      name.value = storedAttempt.name
    }
    const saved = JSON.parse(sessionStorage.getItem(sessionKey) ?? 'null') as { id?: string; token?: string; code?: string; inviteId?: string } | null
    if (saved?.id && saved.token && (!initialCode || (saved.code === initialCode && (!inviteId || saved.inviteId === inviteId)))) {
      token.value = saved.token
      session.value = { id: saved.id, players: [], status: '' }
      void poll()
    }
  } catch { error.value = 'Не удалось прочитать данные входа в этом браузере.' }
}
async function join() {
  if (pending.value) return
  const trimmedName = name.value.trim()
  if (!attempt.value && (!/^\d{6}$/.test(code.value) || !trimmedName)) { error.value = 'Введите шестизначный код и имя.'; return }
  pending.value = true
  error.value = ''
  try {
    // Сохраняем идентификатор и секрет до запроса, чтобы повтор не создавал второго игрока.
    if (!attempt.value) {
      const nextAttempt = { code: code.value, name: trimmedName, ...(inviteId && code.value === initialCode ? { inviteId } : {}), joinId: crypto.randomUUID(), token: makeSecret() }
      sessionStorage.setItem(pendingKey, JSON.stringify(nextAttempt))
      attempt.value = nextAttempt
    }
    const request = attempt.value
    const result = await api.request(apiEndpoints.lobby.join, {
      body: { code: request.code, name: request.name, ...(request.inviteId ? { inviteId: request.inviteId } : {}) },
      headers: { 'X-Join-Request-Id': request.joinId, 'X-Join-Request-Secret': request.token },
    })
    sessionStorage.setItem(sessionKey, JSON.stringify({ id: result.session.id, playerId: result.playerId, token: result.token, code: request.code, inviteId: request.inviteId }))
    sessionStorage.removeItem(pendingKey)
    attempt.value = undefined
    token.value = result.token
    session.value = result.session
    void poll()
  } catch (failure) {
    const e = failure as { data?: { message?: string } }
    error.value = e.data?.message || 'Не удалось подтвердить вход. Повторите запрос с теми же данными.'
  } finally { pending.value = false }
}
async function poll() {
  if (!session.value || !token.value) return
  const current = ++generation
  try {
    const result = await api.request(apiEndpoints.lobby.get(session.value.id), { headers: { 'X-Player-Token': token.value } })
    if (current !== generation) return
    session.value = result
    if (result.status === 'RUNNING' || result.status === 'FINISHED') {
      const state = await api.request(apiEndpoints.lobby.game(result.id), { headers: { 'X-Player-Token': token.value } })
      if (current !== generation) return
      game.value = state
    } else game.value = undefined
    error.value = ''
    if (result.status === 'CLOSED') { expired.value = true; error.value = 'Ведущий закрыл лобби. Вернитесь ко входу, чтобы присоединиться к другой игре.' }
    if (result.status === 'KICKED') { expired.value = true; error.value = 'Ведущий удалил вас из лобби. Вернитесь ко входу, чтобы присоединиться снова.' }
  } catch (failure) {
    if (current !== generation) return
    const status = (failure as { statusCode?: number }).statusCode
    expired.value = status === 401 || status === 410
    error.value = expired.value ? 'Доступ к лобби истёк. Вернитесь ко входу и получите новый код у ведущего.' : 'Связь с лобби потеряна. Повторяем подключение; данные могут устареть.'
  } finally {
    if (current === generation && !expired.value) timer = setTimeout(poll, 3000)
  }
}
function updateGame(state: GameView) {
  generation++
  clearTimeout(timer)
  game.value = state
  if (session.value) session.value = { ...session.value, status: state.status }
  timer = setTimeout(poll, 1000)
}
function returnToJoin() {
  try {
    sessionStorage.removeItem(sessionKey)
    generation++
    clearTimeout(timer)
    session.value = undefined
    game.value = undefined
    token.value = ''
    expired.value = false
    error.value = ''
  } catch { error.value = 'Не удалось очистить данные входа в этом браузере.' }
}
function resetAttempt() {
  try { sessionStorage.removeItem(pendingKey); attempt.value = undefined; error.value = '' }
  catch { error.value = 'Не удалось изменить сохранённые данные входа.' }
}
onMounted(readSaved)
onBeforeUnmount(() => { generation++; clearTimeout(timer) })
</script>

<template>
  <main class="min-h-dvh bg-canvas px-4 py-8 font-sans text-content">
    <div class="mx-auto max-w-xl">
      <h1 class="text-3xl font-semibold">{{ session ? 'Лобби игрока' : 'Вход в игру' }}</h1>
      <p v-if="error" class="mt-4 text-danger" role="alert">{{ error }}</p>
      <template v-if="session">
        <p v-if="session.status !== 'RUNNING' && session.status !== 'FINISHED'" class="my-5 text-muted" role="status">{{ session.status === 'CLOSED' ? 'Лобби закрыто.' : session.status === 'KICKED' ? 'Вы удалены из лобби.' : session.status ? 'Ожидайте ведущего.' : 'Восстанавливаем подключение…' }}</p>
        <LobbyPlayers v-if="session.status === 'LOBBY'" :players="session.players" />
        <GamePanel v-if="game && (session.status === 'RUNNING' || session.status === 'FINISHED')" :session-id="session.id" :game="game" :token="token" :disconnected="!!error" @updated="updateGame" />
        <button type="button" class="mt-4 min-h-11 text-link underline" @click="returnToJoin">{{ expired ? 'Вернуться ко входу' : 'Войти в другую комнату' }}</button>
      </template>
      <form v-else class="mt-6 space-y-4 rounded-control bg-surface p-5" @submit.prevent="join">
        <label class="block">Код игры<input v-model="code" inputmode="numeric" autocomplete="off" maxlength="6" :disabled="pending || !!attempt" class="mt-2 block min-h-11 w-full rounded-control border border-divider bg-canvas px-3 focus-visible:outline focus-visible:outline-2 focus-visible:outline-focus"></label>
        <label class="block">Ваше имя<input v-model="name" autocomplete="nickname" maxlength="80" :disabled="pending || !!attempt" class="mt-2 block min-h-11 w-full rounded-control border border-divider bg-canvas px-3 focus-visible:outline focus-visible:outline-2 focus-visible:outline-focus"></label>
        <p v-if="attempt" class="text-sm text-muted">Данные запроса сохранены. Повторите вход с ними, если ответ потерялся. Изменение данных может создать нового игрока, если сервер уже принял вход.</p>
        <button type="submit" :disabled="pending" class="min-h-11 rounded-control bg-brand-primary px-4 font-semibold focus-visible:outline focus-visible:outline-2 focus-visible:outline-focus disabled:opacity-50">{{ pending ? 'Подключаем…' : attempt ? 'Повторить вход' : 'Войти в игру' }}</button>
        <button v-if="attempt" type="button" :disabled="pending" class="ml-3 min-h-11 text-link underline" @click="resetAttempt">Изменить данные</button>
      </form>
    </div>
  </main>
</template>
