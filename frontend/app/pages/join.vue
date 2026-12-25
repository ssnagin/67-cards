<script setup lang="ts">
// Страница входа игрока в лобби по шестизначному коду (или инвайту):
// восстановление сохранённой сессии, вход-команда с X-Join-Request-Id/Secret (идемпотентность),
// поллинг состояния лобби и игры. Учётные данные живут в sessionStorage (вкладка)
// и localStorage (запомненные комнаты, ключ 67cards:lobby:rooms).
import LobbyPlayers from '~/components/lobby/LobbyPlayers.vue'
import GamePanel from '~/components/lobby/GamePanel.vue'
import BrandLogo from '~/components/brand/BrandLogo.vue'
import InlineAlert from '~/components/ui/InlineAlert.vue'
import AppIcon from '~/components/base/AppIcon.vue'
import PlayerAvatar from '~/components/ui/PlayerAvatar.vue'
import { AVATARS, isAvatarId, randomAvatarId, readStoredAvatar, storeAvatar, type AvatarId } from '~/utils/avatars'
import { useApi } from '~/composables/api/useApi'
import useAppAuth from '~/composables/auth/useAppAuth'
import { apiEndpoints } from '~/utils/apiEndpoints'
import type { LobbySession, GameView } from '~/utils/apiEndpoints'

definePageMeta({ layout: false })
useHead({ title: '67 Cards — Вход в игру' })
const route = useRoute()
const api = useApi()
const auth = useAppAuth()
const identityReady = ref(false)
const accountId = computed(() => auth.status.value === 'authenticated' ? auth.user.value?.id ?? null : null)
const signedIn = computed(() => accountId.value !== null)
async function initializeIdentity() {
  identityReady.value = false
  try {
    await auth.ensureInitialized()
    identityReady.value = true
    readSaved()
  }
  catch { error.value = 'Не удалось проверить профиль. Проверьте соединение и повторите.' }
}
const initialCode = typeof route.query.code === 'string' ? route.query.code : ''
const inviteId = typeof route.query.inviteId === 'string' ? route.query.inviteId : undefined
const code = ref(initialCode)
const name = ref('')
const selectedAvatar = ref<AvatarId>(readStoredAvatar() ?? randomAvatarId())
function chooseAvatar(id: AvatarId) {
  if (pending.value || attempt.value) return
  selectedAvatar.value = id
  storeAvatar(id)
}
const session = ref<LobbySession>()
const game = ref<GameView>()
const token = ref('')
const error = ref('')
const pending = ref(false)
const expired = ref(false)
const pendingKey = computed(() => accountId.value === null ? '67cards:lobby:pending' : `67cards:lobby:pending:user:${accountId.value}`)
const sessionKey = computed(() => accountId.value === null ? '67cards:lobby:session' : `67cards:lobby:session:user:${accountId.value}`)
const rememberedKey = '67cards:lobby:rooms'
type JoinAttempt = { code: string; name: string; avatar?: string; inviteId?: string; joinId: string; token: string }
type SavedSession = { id: string; token: string; code: string; inviteId?: string; playerId?: string; accountId?: number | null }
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
  try { localStorage.setItem(rememberedKey, JSON.stringify([...rememberedSessions().filter(item => item.id !== saved.id || (item.accountId ?? null) !== (saved.accountId ?? null)), saved])) }
  catch { /* Текущая вкладка может переподключиться и без localStorage — через sessionStorage. */ }
}
function forget(id: string) {
  try { localStorage.setItem(rememberedKey, JSON.stringify(rememberedSessions().filter(item => item.id !== id || (item.accountId ?? null) !== accountId.value))) }
  catch { /* Сервер уже отозвал учётные данные — чистить локальную копию не обязательно. */ }
}

function makeSecret() {
  const bytes = crypto.getRandomValues(new Uint8Array(32))
  return btoa(String.fromCharCode(...bytes)).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '')
}
function readSaved() {
  try {
    const storedAttempt = JSON.parse(sessionStorage.getItem(pendingKey.value) ?? 'null') as JoinAttempt | null
    if (storedAttempt && typeof storedAttempt.code === 'string' && typeof storedAttempt.name === 'string' && typeof storedAttempt.joinId === 'string' && typeof storedAttempt.token === 'string') {
      attempt.value = storedAttempt
      code.value = storedAttempt.code
      name.value = storedAttempt.name
      if (isAvatarId(storedAttempt.avatar)) selectedAvatar.value = storedAttempt.avatar
    }
    const inTab = JSON.parse(sessionStorage.getItem(sessionKey.value) ?? 'null') as SavedSession | null
    const saved = inTab?.id && inTab.token && (inTab.accountId ?? null) === accountId.value && (!initialCode || (inTab.code === initialCode && (!inviteId || inTab.inviteId === inviteId)))
      ? inTab : initialCode ? rememberedSessions().find(item => (item.accountId ?? null) === accountId.value && item.code === initialCode && (!inviteId || item.inviteId === inviteId)) : undefined
    if (saved?.id && saved.token) {
      token.value = saved.token
      sessionStorage.setItem(sessionKey.value, JSON.stringify(saved))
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
    // Переиспользуем учётные данные этой комнаты, если вкладку закрыли и открыли заново.
    const saved = !attempt.value ? rememberedSessions().find(item => (item.accountId ?? null) === accountId.value && item.code === code.value && (!inviteId || code.value !== initialCode || item.inviteId === inviteId)) : undefined
    if (saved) {
      try {
        const restored = await api.request(apiEndpoints.lobby.get(saved.id), { headers: { 'X-Player-Token': saved.token } })
        if (restored.status !== 'CLOSED' && restored.status !== 'KICKED') {
          sessionStorage.setItem(sessionKey.value, JSON.stringify(saved))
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
    if (!attempt.value && !signedIn.value && !trimmedName) { error.value = 'Введите имя.'; return }
    // Сохраняем идентификатор и секрет до запроса, чтобы повтор не создавал второго игрока.
    if (!attempt.value) {
      const nextAttempt = { code: code.value, name: signedIn.value ? auth.user.value?.username ?? '' : trimmedName, avatar: selectedAvatar.value, ...(inviteId && code.value === initialCode ? { inviteId } : {}), joinId: crypto.randomUUID(), token: makeSecret() }
      sessionStorage.setItem(pendingKey.value, JSON.stringify(nextAttempt))
      attempt.value = nextAttempt
    }
    const request = attempt.value
    const headers = { 'X-Join-Request-Id': request.joinId, 'X-Join-Request-Secret': request.token }
    const result = signedIn.value
      ? await api.request(apiEndpoints.sessions.join, { body: { code: request.code, ...(request.inviteId ? { inviteId: request.inviteId } : {}), avatar: request.avatar ?? selectedAvatar.value }, headers })
      : await api.request(apiEndpoints.lobby.join, { body: { code: request.code, name: request.name, ...(request.inviteId ? { inviteId: request.inviteId } : {}), avatar: request.avatar ?? selectedAvatar.value }, headers })
    const savedSession = { id: result.session.id, playerId: result.playerId, token: result.token, code: request.code, inviteId: request.inviteId, accountId: accountId.value }
    sessionStorage.setItem(sessionKey.value, JSON.stringify(savedSession))
    remember(savedSession)
    sessionStorage.removeItem(pendingKey.value)
    attempt.value = undefined
    token.value = result.token
    session.value = result.session
    void poll()
  } catch (failure) {
    const e = failure as { data?: { message?: string } }
    error.value = e.data?.message || 'Не удалось подтвердить вход. Повторите запрос с теми же данными.'
  } finally { pending.value = false }
}
/**
 * Поллинг лобби: раз в 3 с в ожидании, раз в 1 с во время игры. generation отбрасывает
 * устаревшие ответы; 401/410 означают, что доступ истёк (лотерейный вход закрыт),
 * прочие ошибки — временная потеря связи, продолжаем поллить.
 */
async function poll() {
  if (!session.value || !token.value) return
  const current = ++generation
  try {
    // Во время игры игрок ходит через игровой эндпоинт: он и токен проверяет, и статус сессии сообщает.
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
    // Поллим чаще, чем минимальный интервал результата, чтобы подключённые игроки успели его увидеть.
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
    sessionStorage.removeItem(sessionKey.value)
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
    // Сначала выясняем судьбу непройденного входа (иначе будет два игрока в одной комнате),
    // затем освобождаем занятое им место.
    try {
      const headers = { 'X-Join-Request-Id': request.joinId, 'X-Join-Request-Secret': request.token }
      const result = signedIn.value
        ? await api.request(apiEndpoints.sessions.join, { body: { code: request.code, ...(request.inviteId ? { inviteId: request.inviteId } : {}), avatar: request.avatar ?? selectedAvatar.value }, headers })
        : await api.request(apiEndpoints.lobby.join, { body: { code: request.code, name: request.name, ...(request.inviteId ? { inviteId: request.inviteId } : {}), avatar: request.avatar ?? selectedAvatar.value }, headers })
      await api.request(apiEndpoints.lobby.leave(result.session.id), { headers: { 'X-Player-Token': result.token } })
    } catch (failure) {
      const status = (failure as { statusCode?: number }).statusCode
      if (status !== 404 && status !== 410) throw failure
    }
    sessionStorage.removeItem(pendingKey.value)
    attempt.value = undefined
    error.value = ''
  } catch { error.value = 'Не удалось проверить предыдущий вход. Повторите попытку, чтобы не создать второго игрока.' }
  finally { pending.value = false }
}
onMounted(() => { void initializeIdentity() })
onBeforeUnmount(() => { generation++; clearTimeout(timer) })
</script>

<template>
  <main class="relative min-h-dvh overflow-hidden bg-canvas px-4 py-6 font-sans text-content sm:py-10">
    <!-- Декоративные ретро-карточки на фоне -->
    <span class="pointer-events-none absolute -left-8 top-16 hidden h-28 w-20 sm:block -rotate-12 rounded-2xl border-4 border-terracotta-300 bg-surface shadow-retro" aria-hidden="true" />
    <span class="pointer-events-none absolute -right-6 top-40 hidden h-32 w-24 sm:block rotate-12 rounded-2xl border-4 border-teal-300 bg-surface shadow-retro" aria-hidden="true" />
    <span class="pointer-events-none absolute bottom-10 left-1/2 hidden h-24 w-20 sm:block -rotate-6 rounded-2xl border-4 border-orange-300 bg-surface shadow-retro opacity-70" aria-hidden="true" />

    <div class="relative mx-auto flex min-h-[calc(100dvh-3rem)] w-full flex-col" :class="session ? 'max-w-5xl' : 'max-w-xl'">
      <div class="flex justify-center"><BrandLogo to="/join" /></div>

      <template v-if="session">
        <div class="mt-6 flex flex-col items-center gap-2 text-center sm:flex-row sm:flex-wrap sm:items-end sm:justify-between sm:gap-3 sm:text-left">
          <div class="min-w-0">
            <p class="eyebrow">67 Cards · игра</p>
            <h1 class="heading-display mt-1 text-3xl sm:text-4xl">Лобби игрока</h1>
          </div>
          <button type="button" class="icon-btn" :disabled="pending" :aria-label="pending ? 'Выходим…' : expired ? 'Вернуться ко входу' : 'Выйти из лобби'" :title="pending ? 'Выходим…' : expired ? 'Вернуться ко входу' : 'Выйти из лобби'" @click="returnToJoin">
            <AppIcon name="arrow-left" :size="15" />
          </button>
        </div>

        <InlineAlert v-if="error" tone="error" class="mt-4">{{ error }}</InlineAlert>

        <div v-if="session.status !== 'RUNNING' && session.status !== 'FINISHED'" class="mt-4">
          <InlineAlert :tone="session.status === 'CLOSED' || session.status === 'KICKED' ? 'warning' : 'info'">
            {{ session.status === 'CLOSED' ? 'Лобби закрыто ведущим.' : session.status === 'KICKED' ? 'Ведущий удалил вас из лобби.' : session.status ? 'Ожидайте начала игры — ведущий скоро запустит её.' : 'Восстанавливаем подключение…' }}
          </InlineAlert>
        </div>

        <div class="mt-4 space-y-4">
          <LobbyPlayers v-if="session.status === 'LOBBY'" :players="session.players" />
          <GamePanel v-if="game && (session.status === 'RUNNING' || session.status === 'FINISHED')" :session-id="session.id" :game="game" :token="token" :disconnected="!!error" @updated="updateGame" />
        </div>
      </template>

      <template v-else>
        <div class="mt-6 text-center">
          <h1 class="heading-display text-4xl sm:text-5xl">Вход в игру</h1>
        </div>

        <form class="retro-panel mt-6 space-y-5 !shadow-retro-lg" @submit.prevent="join">
          <InlineAlert v-if="error" tone="error">{{ error }}</InlineAlert>

          <label class="block">
            <span class="text-sm font-bold">Код игры</span>
            <input
              v-model="code"
              inputmode="numeric"
              autocomplete="off"
              maxlength="6"
              placeholder="000000"
              :disabled="pending || !!attempt"
              class="retro-field mt-1.5 text-center font-display text-[32px] tracking-[0.28em] placeholder:text-muted/50 sm:text-[38px]"
            >
          </label>

          <div v-if="signedIn" class="flex items-center gap-3 rounded-control border-2 border-sage-300 bg-sage-50 px-4 py-3 text-sm font-semibold text-sage-800">
            <PlayerAvatar :avatar="selectedAvatar" :name="auth.user.value?.username" size="md" highlight />
            <span>Вы войдёте как <strong class="break-words">{{ auth.user.value?.username }}</strong></span>
          </div>
          <p v-else-if="!identityReady" class="flex items-center gap-2 text-sm text-muted" role="status"><span class="skeleton h-4 w-4 !rounded-full" /> Проверяем профиль…</p>
          <label v-else class="block">
            <span class="text-sm font-bold">Ваше имя</span>
            <input v-model="name" autocomplete="nickname" maxlength="80" placeholder="Как вас объявить" :disabled="pending || !!attempt" class="retro-field mt-1.5">
          </label>

          <div v-if="signedIn || identityReady" class="block">
            <span class="text-sm font-bold">Ваш аватар</span>
            <div class="mt-2 grid grid-cols-5 gap-2" role="group" aria-label="Выбор аватара">
              <button
                v-for="(avatar, index) in AVATARS"
                :key="avatar.id"
                type="button"
                class="avatar-choice"
                :class="{ 'avatar-choice--selected': selectedAvatar === avatar.id }"
                :disabled="pending || !!attempt"
                :aria-pressed="selectedAvatar === avatar.id"
                :aria-label="`Выбрать аватар ${index + 1}`"
                @click="chooseAvatar(avatar.id)"
              >
                <PlayerAvatar :avatar="avatar.id" :size="'lg'" :highlight="selectedAvatar === avatar.id" />
                <span v-if="selectedAvatar === avatar.id" class="avatar-choice__check" aria-hidden="true">✓</span>
              </button>
            </div>
          </div>

          <div v-if="attempt" class="rounded-control border-2 border-orange-300 bg-orange-50 px-4 py-3 text-sm leading-5 text-orange-800" role="status">
            Данные входа сохранены. Перед изменением мы проверим, не был ли вход уже принят.
          </div>

          <div class="flex flex-col gap-2">
            <button v-if="!identityReady" type="button" class="link self-start text-sm" @click="initializeIdentity">Повторить проверку профиля</button>
            <button type="submit" :disabled="pending || !identityReady" class="btn-primary w-full !min-h-12 !text-base" :aria-label="pending ? 'Подключаем…' : attempt ? 'Повторить вход' : 'Войти в игру'" :title="pending ? 'Подключаем…' : attempt ? 'Повторить вход' : 'Войти в игру'">
              <AppIcon name="play" :size="16" />
            </button>
            <button v-if="attempt" type="button" :disabled="pending" class="btn-ghost" @click="resetAttempt">Изменить данные</button>
          </div>
        </form>
      </template>
    </div>
  </main>
</template>

<style scoped>
.avatar-choice {
  position: relative;
  display: grid;
  place-items: center;
  min-height: 56px;
  padding: 4px;
  border-radius: 1rem;
  border: 2px solid transparent;
  background: transparent;
  transition: transform 160ms cubic-bezier(0.34, 1.56, 0.64, 1), border-color 160ms ease, background-color 160ms ease;
}

.avatar-choice:hover:not(:disabled) {
  transform: translateY(-2px) scale(1.04);
  background: #fef1de;
}

.avatar-choice:focus-visible {
  outline: 2px solid var(--color-focus);
  outline-offset: 2px;
}

.avatar-choice--selected {
  border-color: #b94b30;
  background: #fde7cf;
  box-shadow: 0 3px 0 rgba(133, 50, 31, 0.25);
  transform: translateY(-2px) scale(1.04);
}

.avatar-choice:disabled {
  cursor: not-allowed;
  opacity: 0.55;
}

.avatar-choice__check {
  position: absolute;
  right: -2px;
  bottom: 0;
  display: grid;
  width: 20px;
  height: 20px;
  place-items: center;
  border-radius: 999px;
  border: 2px solid #fff9f0;
  background: #b94b30;
  color: #fff9f0;
  font-size: 11px;
  font-weight: 800;
  line-height: 1;
}

@media (prefers-reduced-motion: reduce) {
  .avatar-choice { transition: none; }
  .avatar-choice:hover:not(:disabled),
  .avatar-choice--selected { transform: none; }
}
</style>
