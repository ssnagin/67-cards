<script setup lang="ts">
import MediaImage from '~/components/content/MediaImage.vue'
import { useApi } from '~/composables/api/useApi'
import { apiEndpoints, type AuctionView } from '~/utils/apiEndpoints'

const props = defineProps<{ sessionId: string; host?: boolean; token?: string; disconnected?: boolean }>()
const api = useApi()
const auction = ref<AuctionView>()
const now = ref(Date.now())
const clockOffset = ref(0)
const amount = ref<number | null>(null)
const pending = ref(false)
const error = ref('')
const notice = ref('')
const confirmClose = ref(false)
const pendingKey = `67cards:pending-auction-bid:${props.sessionId}`
type Attempt = { roundId: string; commandId: string; amount: number }
let attempt: Attempt | undefined
let lastRoundId = ''
let timer: ReturnType<typeof setTimeout> | undefined
let ticker: ReturnType<typeof setInterval> | undefined
let lastFetch = 0
let refreshing = false
let stopped = false

function readAttempt() {
  try {
    const raw = sessionStorage.getItem(pendingKey)
    if (!raw) return
    const value = JSON.parse(raw) as Attempt
    if (typeof value?.roundId === 'string' && typeof value?.commandId === 'string' && Number.isInteger(value?.amount)) attempt = value
    else sessionStorage.removeItem(pendingKey)
  } catch { try { sessionStorage.removeItem(pendingKey) } catch { /* storage unavailable */ } }
}
function saveAttempt() {
  try { if (attempt) sessionStorage.setItem(pendingKey, JSON.stringify(attempt)); else sessionStorage.removeItem(pendingKey) } catch { /* storage unavailable */ }
}
function clearAttempt() { attempt = undefined; saveAttempt() }

const remainingMs = computed(() => {
  const deadline = auction.value?.deadline
  return deadline ? Math.max(0, Date.parse(deadline) - now.value - clockOffset.value) : 0
})
const remainingSeconds = computed(() => Math.ceil(remainingMs.value / 1000))
const opensIn = computed(() => {
  const opensAt = auction.value?.opensAt
  return opensAt ? Math.max(0, Math.ceil((Date.parse(opensAt) - now.value - clockOffset.value) / 1000)) : 0
})
const openEnough = computed(() => {
  const current = auction.value
  if (current?.phase !== 'OPEN') return false
  return current.closeMode === 'HOST' || remainingMs.value > 0
})
const leading = computed(() => !!auction.value?.viewerId && auction.value.leaderId === auction.value.viewerId)
const outbid = computed(() => !props.host && auction.value?.phase === 'OPEN' && auction.value.myBid !== null && !!auction.value.viewerId && auction.value.leaderId !== auction.value.viewerId)
const amountError = computed(() => {
  if (props.host || amount.value === null || amount.value === undefined) return ''
  const value = amount.value
  if (!Number.isInteger(value)) return 'Введите целое число баллов.'
  if (value < (auction.value?.minimumBid ?? 0)) return `Минимальная ставка — ${auction.value?.minimumBid ?? 0} баллов.`
  if (auction.value?.balance !== null && auction.value?.balance !== undefined && value > auction.value.balance) return 'Ставка превышает ваш баланс.'
  return ''
})
const canSubmit = computed(() => !pending.value && !props.disconnected && openEnough.value && amount.value !== null && !amountError.value)
const leadingBid = computed(() => auction.value?.bids[0])

function applyState(result: AuctionView) {
  const changed = result.roundId !== lastRoundId
  auction.value = result
  clockOffset.value = Date.parse(result.serverNow) - Date.now()
  if (changed) {
    lastRoundId = result.roundId
    error.value = ''
    notice.value = ''
    confirmClose.value = false
    if (attempt && attempt.roundId !== result.roundId) clearAttempt()
    amount.value = attempt ? attempt.amount : null
  }
  // A saved command may have reached the server before the page was reloaded.
  if (attempt && !props.host && result.myBid !== null && result.myBid >= attempt.amount) {
    const confirmed = attempt
    clearAttempt()
    if (amount.value === confirmed.amount) amount.value = null
    if (!notice.value) notice.value = 'Ставка уже принята.'
  }
  if (result.phase === 'RESULT') confirmClose.value = false
}

async function refresh() {
  if (stopped || refreshing) return
  refreshing = true
  lastFetch = Date.now()
  try {
    const result = props.host
      ? await api.request(apiEndpoints.sessions.auction(props.sessionId))
      : await api.request(apiEndpoints.lobby.auction(props.sessionId), { headers: { 'X-Player-Token': props.token ?? '' } })
    if (stopped) return
    applyState(result)
    error.value = ''
  } catch (failure) {
    if (!stopped) error.value = (failure as { data?: { message?: string } }).data?.message || 'Не удалось обновить торги. Повторяем подключение.'
  } finally {
    refreshing = false
    if (!stopped) {
      clearTimeout(timer)
      timer = setTimeout(() => { void refresh() }, 1000)
    }
  }
}

// The countdown is local and approximate; reaching zero only asks the server for the settled state.
function tick() {
  now.value = Date.now()
  const current = auction.value
  if (!current || props.disconnected) return
  const due = (current.phase === 'PREPARING' && opensIn.value === 0)
    || (current.phase === 'OPEN' && current.closeMode === 'TIMED' && remainingMs.value === 0)
  if (due && Date.now() - lastFetch > 500) void refresh()
}

onMounted(() => {
  readAttempt()
  if (attempt) amount.value = attempt.amount
  ticker = setInterval(tick, 250)
  void refresh()
})
onBeforeUnmount(() => { stopped = true; clearTimeout(timer); clearInterval(ticker) })

watch(amount, value => {
  if (attempt && value !== attempt.amount) {
    clearAttempt()
    notice.value = 'Сумма изменена. При отправке будет создана новая ставка.'
  }
})

async function bid() {
  const current = auction.value
  if (!current || pending.value || props.disconnected || !openEnough.value) return
  if (amount.value === null || amountError.value) { error.value = amountError.value || 'Укажите сумму ставки.'; return }
  const value = amount.value
  if (!attempt || attempt.roundId !== current.roundId || attempt.amount !== value) {
    attempt = { roundId: current.roundId, commandId: crypto.randomUUID(), amount: value }
  }
  saveAttempt()
  pending.value = true
  error.value = ''
  notice.value = ''
  try {
    const result = await api.request(apiEndpoints.lobby.auctionBid(props.sessionId), { body: attempt, headers: { 'X-Player-Token': props.token ?? '' } })
    const accepted = attempt
    applyState(result)
    if (result.myBid !== null && result.myBid >= value) {
      if (attempt?.commandId === accepted.commandId) clearAttempt()
      amount.value = null
      notice.value = 'Ставка принята.'
    } else {
      clearAttempt()
    }
  } catch (failure) {
    const response = failure as { statusCode?: number; status?: number; data?: { message?: string } }
    const status = response.statusCode ?? response.status
    // Only an uncertain transport or server failure keeps the command for an exact retry.
    // A definitive rejection starts a fresh command on the next attempt.
    if (status && status < 500) clearAttempt()
    error.value = response.data?.message || (status && status < 500 ? 'Ставка отклонена.' : 'Не удалось подтвердить ставку. Повторите тот же запрос.')
  } finally {
    pending.value = false
  }
}

async function close() {
  const current = auction.value
  if (!current || pending.value || props.disconnected) return
  pending.value = true
  error.value = ''
  try {
    const result = await api.request(apiEndpoints.sessions.auctionClose(props.sessionId), {
      body: { roundId: current.roundId },
    })
    applyState(result)
    confirmClose.value = false
  } catch (failure) {
    error.value = (failure as { data?: { message?: string } }).data?.message || 'Не удалось завершить торги.'
  } finally {
    pending.value = false
  }
}
</script>

<template>
  <section class="rounded-control bg-surface p-5" aria-label="Аукцион">
    <h2 class="text-xl font-semibold">Аукцион</h2>
    <p v-if="error" role="alert" class="mt-3 break-words text-danger">{{ error }}</p>
    <p v-if="notice" role="status" class="mt-3">{{ notice }}</p>
    <p v-if="!auction" role="status">Загружаем лот…</p>
    <template v-else>
      <h3 class="mt-3 break-words text-lg font-semibold">{{ auction.lot.title || 'Лот без названия' }}</h3>
      <p v-if="auction.lot.description" class="mt-2 whitespace-pre-wrap break-words">{{ auction.lot.description }}</p>
      <p class="mt-2 break-words"><span class="text-muted">Награда или эффект:</span> {{ auction.lot.reward || 'не указаны' }}</p>
      <MediaImage v-if="auction.lot.imageId" :path="host ? `/api/sessions/${sessionId}/game/images/${auction.lot.imageId}` : `/api/lobby/${sessionId}/game/images/${auction.lot.imageId}`" :player-token="host ? undefined : token" alt="Изображение лота" />

      <p v-if="auction.phase === 'PREPARING'" class="mt-3 text-muted" role="status">Приготовьтесь: торги откроются через {{ opensIn }} сек.</p>
      <p v-else-if="auction.phase === 'OPEN' && auction.closeMode === 'TIMED' && remainingMs > 0" class="mt-3 text-muted" aria-live="off">До завершения торгов: примерно {{ remainingSeconds }} сек.</p>
      <p v-else-if="auction.phase === 'OPEN' && auction.closeMode === 'TIMED'" class="mt-3 text-muted" role="status">Время вышло. Ожидаем подтверждения сервера.</p>
      <p v-else-if="auction.phase === 'OPEN' && host" class="mt-3 text-muted" role="status">Торги идут. Завершите их, когда будете готовы.</p>

      <p class="mt-3 break-words">Начальная цена: {{ auction.lot.startPrice }} баллов</p>
      <p class="mt-1 break-words">Текущая ставка: {{ auction.currentBid ?? 'пока нет' }}</p>
      <p v-if="auction.leaderName" class="mt-1 break-words">Лидирует: {{ auction.leaderName }}</p>
      <p v-if="auction.phase !== 'RESULT' && auction.closeMode === 'TIMED'" class="text-sm text-muted">Шаг ставки задан настройками лота; сервер проверяет минимальную следующую сумму.</p>

      <template v-if="!host">
        <p v-if="auction.balance !== null" class="mt-2 text-muted">Ваш баланс: {{ auction.balance }} баллов</p>
        <p class="mt-1 break-words">Минимальная следующая ставка: {{ auction.minimumBid }} баллов</p>
        <p v-if="auction.myBid !== null" class="mt-1 break-words">Ваша лучшая ставка: {{ auction.myBid }} баллов</p>
        <p v-if="auction.phase === 'OPEN' && leading" class="mt-2 text-link" role="status">✓ Вы лидируете. Можно повысить свою ставку.</p>
        <p v-else-if="outbid" class="mt-2 text-warning" role="status">Вашу ставку перебили. Следующая минимальная — {{ auction.minimumBid }} баллов.</p>
        <form v-if="openEnough" class="mt-3 space-y-2" novalidate @submit.prevent="bid">
          <label class="block">Сумма ставки, баллов
            <input v-model.number="amount" type="number" inputmode="numeric" step="1" :min="auction.minimumBid" :max="auction.balance ?? undefined" :disabled="pending || disconnected" :aria-invalid="!!amountError" :aria-describedby="amountError ? 'auction-amount-error' : undefined" class="mt-1 min-h-11 w-full rounded-control border border-divider bg-canvas px-3">
          </label>
          <p v-if="amountError" id="auction-amount-error" class="text-sm text-danger" role="alert">{{ amountError }}</p>
          <p v-else class="text-sm text-muted">Не меньше {{ auction.minimumBid }}<template v-if="auction.balance !== null"> и не больше вашего баланса {{ auction.balance }}</template>.</p>
          <div class="flex flex-wrap gap-2">
            <button type="button" class="min-h-11 rounded-control border border-divider px-3 disabled:opacity-50" :disabled="pending || disconnected" @click="amount = auction.minimumBid">Минимум</button>
            <button v-if="attempt && attempt.amount === amount" type="submit" :disabled="pending || disconnected" class="min-h-11 rounded-control bg-brand-primary px-4 disabled:opacity-50">{{ pending ? 'Отправляем…' : 'Повторить ставку' }}</button>
            <button v-else type="submit" :disabled="!canSubmit" class="min-h-11 rounded-control bg-brand-primary px-4 disabled:opacity-50">{{ pending ? 'Отправляем…' : 'Сделать ставку' }}</button>
          </div>
        </form>
      </template>

      <div v-if="host && openEnough" class="mt-4 space-y-3">
        <div v-if="auction.bids.length" class="space-y-2">
          <p class="font-semibold">Принятые ставки</p>
          <p class="text-sm text-muted">Побеждает наибольшая ставка.</p>
          <ul class="max-h-64 space-y-1 overflow-y-auto">
            <li v-for="entry in auction.bids" :key="entry.id" class="break-words rounded-control border border-divider px-3 py-2">
              {{ entry.playerName }} — {{ entry.amount }} баллов
            </li>
          </ul>
        </div>
        <p v-else class="text-muted">Принятых ставок нет.</p>
        <button v-if="!confirmClose" type="button" class="min-h-11 text-danger underline disabled:opacity-50" :disabled="pending || disconnected" @click="confirmClose = true">Завершить торги</button>
        <div v-else role="group" aria-label="Подтверждение завершения торгов" class="rounded-control border border-divider p-3">
          <p v-if="leadingBid">Завершить торги? Победитель — <strong class="break-words">{{ leadingBid.playerName }}</strong> с наибольшей ставкой <strong>{{ leadingBid.amount }}</strong> баллов, с него спишется эта сумма. Отменить результат нельзя.</p>
          <p v-else>Завершить торги? Ставок нет — лот будет пропущен, баллы ни с кого не спишутся.</p>
          <button type="button" class="mr-4 mt-2 min-h-11 text-danger underline disabled:opacity-50" :disabled="pending || disconnected" @click="close">{{ pending ? 'Завершаем…' : leadingBid ? 'Завершить и списать' : 'Пропустить лот' }}</button>
          <button type="button" class="mt-2 min-h-11 underline" :disabled="pending" @click="confirmClose = false">Отмена</button>
        </div>
      </div>

      <div v-if="auction.phase === 'RESULT'" class="mt-4 rounded-control bg-raised p-4" role="status">
        <template v-if="auction.winnerName">
          <p class="break-words">Победитель: <strong>{{ auction.winnerName }}</strong></p>
          <p v-if="auction.winningBid !== null" class="mt-1">Оплачено: {{ auction.winningBid }} баллов</p>
          <p class="mt-1 break-words">Награда: {{ auction.lot.reward || 'не указана' }}</p>
          <p v-if="!host && auction.viewerId && auction.winnerId === auction.viewerId" class="mt-2 text-link">✓ Вы победили в этом лоте.</p>
          <p v-else-if="!host && auction.myBid !== null" class="mt-2 text-muted">✕ Ваша ставка не победила.</p>
        </template>
        <p v-else>Ставок не было — лот пропущен.</p>
      </div>
    </template>
  </section>
</template>
