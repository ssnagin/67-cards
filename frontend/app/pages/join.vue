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
const rememberedKey = '67cards:lobby:rooms'
type JoinAttempt = { code: string; name: string; inviteId?: string; joinId: string; token: string }
type SavedSession = { id: string; token: string; code: string; inviteId?: string; playerId?: string }
const attempt = ref<JoinAttempt>()
let timer: ReturnType<typeof setTimeout> | undefined
let generation = 0

function rememberedSessions(): SavedSession[] {
  try {
    const saved: unknown = JSON.parse(localStorage.getItem(rememberedKey) ?? '[]')
    if (!Array.isArray(saved)) return []
    return saved.filter((item): item is SavedSession => !!item && typeof item.id === 'string' && typeof item.token === 'string' && typeof item.code === 'string')
  } catch { return [] }
}
function remember(saved: SavedSession) {
  try { localStorage.setItem(rememberedKey, JSON.stringify([...rememberedSessions().filter(item => item.id !== saved.id), saved])) }
  catch { /* The current tab can still reconnect using sessionStorage. */ }
}
function forget(id: string) {
  try { localStorage.setItem(rememberedKey, JSON.stringify(rememberedSessions().filter(item => item.id !== id))) }
  catch { /* The server has already invalidated the credential. */ }
}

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
    const inTab = JSON.parse(sessionStorage.getItem(sessionKey) ?? 'null') as SavedSession | null
    const saved = inTab?.id && inTab.token && (!initialCode || (inTab.code === initialCode && (!inviteId || inTab.inviteId === inviteId)))
      ? inTab : initialCode ? rememberedSessions().find(item => item.code === initialCode && (!inviteId || item.inviteId === inviteId)) : undefined
    if (saved?.id && saved.token) {
      token.value = saved.token
      sessionStorage.setItem(sessionKey, JSON.stringify(saved))
      remember(saved)
      session.value = { id: saved.id, players: [], status: '' }
      void poll()
    }
  } catch { error.value = 'Не удалось прочитать данные входа в этом браузере.' }
}
async function join() {
  if (pending.value) return
  const trimmedName = name.value.trim()
  if (!attempt.value && !/^\d{6}$/.test(code.value)) { error.value = 'Введите шестизначный код.'; return }
  pending.value = true
  error.value = ''
  try {
    // Reuse the credential for this room after a tab was closed or reopened.
    const saved = !attempt.value ? rememberedSessions().find(item => item.code === code.value && (!inviteId || code.value !== initialCode || item.inviteId === inviteId)) : undefined
    if (saved) {
      try {
        const restored = await api.request(apiEndpoints.lobby.get(saved.id), { headers: { 'X-Player-Token': saved.token } })
        if (restored.status !== 'CLOSED' && restored.status !== 'KICKED') {
          sessionStorage.setItem(sessionKey, JSON.stringify(saved))
          token.value = saved.token
          session.value = restored
          void poll()
          return
        }
        forget(saved.id)
      } catch (failure) {
        const status = (failure as { statusCode?: number }).statusCode
        if (status !== 401 && status !== 404 && status !== 410) throw failure
        forget(saved.id)
      }
    }
    if (!attempt.value && !trimmedName) { error.value = 'Введите имя.'; return }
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
    const savedSession = { id: result.session.id, playerId: result.playerId, token: result.token, code: request.code, inviteId: request.inviteId }
    sessionStorage.setItem(sessionKey, JSON.stringify(savedSession))
    remember(savedSession)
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
    // During play the game endpoint already validates the token and reports session status.
    const result = session.value.status === 'RUNNING' ? session.value : await api.request(apiEndpoints.lobby.get(session.value.id), { headers: { 'X-Player-Token': token.value } })
    if (current !== generation) return
    session.value = result
    if (result.status === 'RUNNING' || result.status === 'FINISHED') {
      const state = await api.request(apiEndpoints.lobby.game(result.id), { headers: { 'X-Player-Token': token.value } })
      if (current !== generation) return
      game.value = state
      session.value = { ...result, status: state.status }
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
    // Poll more frequently than the shortest result interval so connected players can see it.
    if (current === generation && !expired.value) timer = setTimeout(poll, resultPollInterval())
  }
}
function resultPollInterval() { return session.value?.status === 'RUNNING' ? 1000 : 3000 }
function updateGame(state: GameView) {
  generation++
  clearTimeout(timer)
  game.value = state
  if (session.value) session.value = { ...session.value, status: state.status }
  timer = setTimeout(poll, 1000)
}
async function returnToJoin() {
  if (pending.value || !session.value) return
  pending.value = true
  try {
    if (!expired.value) {
      try {
        await api.request(apiEndpoints.lobby.leave(session.value.id), { headers: { 'X-Player-Token': token.value } })
      } catch (failure) {
        const status = (failure as { statusCode?: number }).statusCode
        if (status !== 401 && status !== 410) throw failure
      }
    }
    forget(session.value.id)
    sessionStorage.removeItem(sessionKey)
    generation++
    clearTimeout(timer)
    session.value = undefined
    game.value = undefined
    token.value = ''
    expired.value = false
    error.value = ''
  } catch { error.value = 'Не удалось выйти из лобби. Проверьте соединение и повторите.' }
  finally { pending.value = false }
}
async function resetAttempt() {
  if (!attempt.value || pending.value) return
  pending.value = true
  const request = attempt.value
  try {
    // Resolve an uncertain join before abandoning its receipt, then leave that seat.
    try {
      const result = await api.request(apiEndpoints.lobby.join, {
        body: { code: request.code, name: request.name, ...(request.inviteId ? { inviteId: request.inviteId } : {}) },
        headers: { 'X-Join-Request-Id': request.joinId, 'X-Join-Request-Secret': request.token },
      })
      await api.request(apiEndpoints.lobby.leave(result.session.id), { headers: { 'X-Player-Token': result.token } })
    } catch (failure) {
      const status = (failure as { statusCode?: number }).statusCode
      if (status !== 404 && status !== 410) throw failure
    }
    sessionStorage.removeItem(pendingKey)
    attempt.value = undefined
    error.value = ''
  } catch { error.value = 'Не удалось проверить предыдущий вход. Повторите попытку, чтобы не создать второго игрока.' }
  finally { pending.value = false }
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
        <button type="button" class="mt-4 min-h-11 text-link underline disabled:opacity-50" :disabled="pending" @click="returnToJoin">{{ pending ? 'Выходим…' : expired ? 'Вернуться ко входу' : 'Выйти из лобби' }}</button>
      </template>
      <form v-else class="mt-6 space-y-4 rounded-control bg-surface p-5" @submit.prevent="join">
        <label class="block">Код игры<input v-model="code" inputmode="numeric" autocomplete="off" maxlength="6" :disabled="pending || !!attempt" class="mt-2 block min-h-11 w-full rounded-control border border-divider bg-canvas px-3 focus-visible:outline focus-visible:outline-2 focus-visible:outline-focus"></label>
        <label class="block">Ваше имя<input v-model="name" autocomplete="nickname" maxlength="80" :disabled="pending || !!attempt" class="mt-2 block min-h-11 w-full rounded-control border border-divider bg-canvas px-3 focus-visible:outline focus-visible:outline-2 focus-visible:outline-focus"></label>
        <p v-if="attempt" class="text-sm text-muted">Данные входа сохранены. Перед изменением мы проверим, не был ли вход уже принят.</p>
        <button type="submit" :disabled="pending" class="min-h-11 rounded-control bg-brand-primary px-4 font-semibold focus-visible:outline focus-visible:outline-2 focus-visible:outline-focus disabled:opacity-50">{{ pending ? 'Подключаем…' : attempt ? 'Повторить вход' : 'Войти в игру' }}</button>
        <button v-if="attempt" type="button" :disabled="pending" class="ml-3 min-h-11 text-link underline" @click="resetAttempt">Изменить данные</button>
      </form>
    </div>
  </main>
</template>
