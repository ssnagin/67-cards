<script setup lang="ts">
import MediaImage from '~/components/content/MediaImage.vue'
import StatusBadge from '~/components/ui/StatusBadge.vue'
import PlayerAvatar from '~/components/ui/PlayerAvatar.vue'
import NumberInput from '~/components/ui/NumberInput.vue'
import { useApi } from '~/composables/api/useApi'
import { apiEndpoints, type AuctionView } from '~/utils/apiEndpoints'

// Панель аукциона для лобби и ведущего: поллинг состояния торгов, ставка с
// идемпотентным повтором (commandId переживает перезагрузку страницы) и отсчёты
// по серверным часам. Команды дедуплицируются сервером, поэтому неуспешную
// отправку можно повторять тем же запросом, не опасаясь двойного списания.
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
// Ставка хранится в sessionStorage как команда (roundId + commandId + сумма):
// если страница перезагрузилась до ответа сервера, повторный запрос уйдёт с тем же
// commandId и сервер не создаст вторую ставку. Ключ привязан к сессии.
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
  } catch { try { sessionStorage.removeItem(pendingKey) } catch { /* хранилище недоступно */ } }
}
function saveAttempt() {
  try { if (attempt) sessionStorage.setItem(pendingKey, JSON.stringify(attempt)); else sessionStorage.removeItem(pendingKey) } catch { /* хранилище недоступно */ }
}
function clearAttempt() { attempt = undefined; saveAttempt() }

// Отсчёты считаются по серверным часам: clockOffset — поправка локальных часов
// относительно serverNow из ответа, иначе дедлайны «плывут» при расхождении времени.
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
    // Команды старого раунда уже неактуальны: не переносим их в новый лот.
    if (attempt && attempt.roundId !== result.roundId) clearAttempt()
    amount.value = attempt ? attempt.amount : null
  }
  // Сохранённая команда могла уйти на сервер ещё до перезагрузки страницы:
  // если сервер уже принял нашу ставку — гасим её и сообщаем игроку.
  if (attempt && !props.host && result.myBid !== null && result.myBid >= attempt.amount) {
    const confirmed = attempt
    clearAttempt()
    if (amount.value === confirmed.amount) amount.value = null
    if (!notice.value) notice.value = 'Ставка уже принята.'
  }
  if (result.phase === 'RESULT') confirmClose.value = false
}

// Поллинг сам перепланирует себя через 1 с после каждого ответа; refreshing
// защищает от наложения запросов, stopped — от применения ответа после размонтирования.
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

// Отсчёт локальный и приблизительный: его ноль лишь провоцирует запрос к серверу
// за подтверждённым состоянием, решение о закрытии торгов принимает сервер.
// Тик 250 мс даёт плавный отсчёт; порог 500 мс не даёт спамить запросом near дедлайна.
function tick() {
  now.value = Date.now()
  const current = auction.value
  if (!current || props.disconnected) return
  const due = (current.phase === 'PREPARING' && opensIn.value === 0)
    || (current.phase === 'OPEN' && current.closeMode === 'TIMED' && remainingMs.value === 0)
  if (due && Date.now() - lastFetch > 500) void refresh()
}

// Два таймера: 250-мс тик для плавного отсчёта и опрос-таймер поллинга;
// оба гасятся при размонтировании, stopped запрещает поздние ответы.
onMounted(() => {
  readAttempt()
  if (attempt) amount.value = attempt.amount
  ticker = setInterval(tick, 250)
  void refresh()
})
onBeforeUnmount(() => { stopped = true; clearTimeout(timer); clearInterval(ticker) })

// Изменение суммы делает сохранённую команду уже не «повтором», а новой ставкой:
// сбрасываем её и предупреждаем игрока.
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
  // Та же раунд+сумма — та же команда (тот же commandId): сервер дедуплицирует
  // повтор и не принимает ставку дважды. Новый commandId — только при смене раунда или суммы.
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
    // Команду сохраняем только при неопределённом исходе (обрыв связи или 5xx):
    // повтор уйдёт с тем же commandId. Определённый отказ (4xx) означает, что
    // сервер ставку отверг — следующая попытка начнёт новый commandId.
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
  <section class="retro-panel max-sm:text-center" aria-label="Аукцион">
    <div class="flex flex-wrap items-center justify-between gap-2 max-sm:justify-center">
      <h2 class="heading-display text-xl">Аукцион</h2>
      <StatusBadge tone="navy">{{ auction?.phase === 'RESULT' ? 'Итог лота' : auction?.phase === 'PREPARING' ? 'Отсчёт' : 'Торги' }}</StatusBadge>
    </div>
    <p v-if="error" role="alert" class="mt-3 break-words rounded-control border-2 border-danger/40 bg-red-50 px-3 py-2 text-sm font-semibold text-danger">{{ error }}</p>
    <p v-if="notice" role="status" class="mt-3 text-sm font-semibold text-teal-700">{{ notice }}</p>
    <p v-if="!auction" class="mt-3 flex items-center gap-2 text-muted" role="status"><span class="skeleton h-4 w-4 !rounded-full" /> Загружаем лот…</p>
    <template v-else>
      <div class="mt-4 rounded-control border-2 border-divider bg-raised p-4">
        <StatusBadge tone="orange">Лот</StatusBadge>
        <h3 class="heading-display mt-2 break-words text-lg">{{ auction.lot.title || 'Лот без названия' }}</h3>
        <p v-if="auction.lot.description" class="mt-2 whitespace-pre-wrap break-words text-sm leading-6">{{ auction.lot.description }}</p>
        <p class="mt-2 break-words text-sm"><span class="text-muted">Награда или эффект:</span> {{ auction.lot.reward || 'не указаны' }}</p>
        <MediaImage v-if="auction.lot.imageId" class="mt-2" :path="host ? `/api/sessions/${sessionId}/game/images/${auction.lot.imageId}` : `/api/lobby/${sessionId}/game/images/${auction.lot.imageId}`" :player-token="host ? undefined : token" alt="Изображение лота" />
      </div>

      <p v-if="auction.phase === 'PREPARING'" class="mt-3 text-sm font-semibold text-teal-700" role="status">Приготовьтесь: торги откроются через {{ opensIn }} сек.</p>
      <p v-else-if="auction.phase === 'OPEN' && auction.closeMode === 'TIMED' && remainingMs > 0" class="mt-3 text-sm font-semibold text-teal-700" aria-live="off">До завершения торгов: примерно {{ remainingSeconds }} сек.</p>
      <p v-else-if="auction.phase === 'OPEN' && auction.closeMode === 'TIMED'" class="mt-3 text-sm font-semibold text-orange-700" role="status">Время вышло. Ожидаем подтверждения сервера.</p>


      <dl class="mt-4 grid gap-2 text-sm sm:grid-cols-3">
        <div class="rounded-control border-2 border-divider bg-surface px-3 py-2"><dt class="text-xs font-semibold uppercase tracking-wider text-muted">Начальная цена</dt><dd class="mt-0.5 text-lg font-bold tabular-nums">{{ auction.lot.startPrice }} баллов</dd></div>
        <div class="rounded-control border-2 border-divider bg-surface px-3 py-2"><dt class="text-xs font-semibold uppercase tracking-wider text-muted">Текущая ставка</dt><dd class="mt-0.5 text-lg font-bold tabular-nums">{{ auction.currentBid ?? 'пока нет' }}</dd></div>
        <div class="rounded-control border-2 border-divider bg-surface px-3 py-2">
          <dt class="text-xs font-semibold uppercase tracking-wider text-muted">Лидирует</dt>
          <dd class="mt-0.5 flex items-center gap-2 break-words text-lg font-bold">
            <PlayerAvatar v-if="auction.leaderName" :avatar="auction.leaderAvatar" :name="auction.leaderName" size="sm" highlight />
            <span>{{ auction.leaderName ?? '—' }}</span>
          </dd>
        </div>
      </dl>


      <template v-if="!host">
        <div class="mt-4 flex flex-wrap gap-2 text-sm">
          <span v-if="auction.balance !== null" class="badge badge-sage">Баланс: {{ auction.balance }}</span>
          <span class="badge badge-navy">Минимум: {{ auction.minimumBid }}</span>
          <span v-if="auction.myBid !== null" class="badge">Ваша ставка: {{ auction.myBid }}</span>
        </div>
        <p v-if="auction.phase === 'OPEN' && leading" class="mt-3 rounded-control border-2 border-sage-400 bg-sage-50 px-3 py-2 text-sm font-bold text-sage-800" role="status">✓ Вы лидируете. Можно повысить свою ставку.</p>
        <p v-else-if="outbid" class="mt-3 rounded-control border-2 border-orange-300 bg-orange-50 px-3 py-2 text-sm font-bold text-orange-800" role="status">! Вашу ставку перебили. Следующая минимальная — {{ auction.minimumBid }} баллов.</p>
        <form v-if="openEnough" class="mt-4 space-y-2" novalidate @submit.prevent="bid">
          <label class="block text-sm font-semibold">Сумма ставки, баллов
            <NumberInput
              v-model.number="amount"
              class="mt-1"
              step="1"
              :min="auction.minimumBid"
              :max="auction.balance ?? undefined"
              :disabled="pending || disconnected"
              :invalid="!!amountError"
              :described-by="amountError ? 'auction-amount-error' : undefined"
              required
            />
          </label>
          <p v-if="amountError" id="auction-amount-error" class="text-sm font-semibold text-danger" role="alert">{{ amountError }}</p>
          <p v-else class="text-sm text-muted">Не меньше {{ auction.minimumBid }}<template v-if="auction.balance !== null"> и не больше вашего баланса {{ auction.balance }}</template>.</p>
          <div class="flex flex-wrap gap-2">
            <button type="button" class="btn-secondary !min-h-11 !px-3" :disabled="pending || disconnected" @click="amount = auction.minimumBid">Минимум</button>
            <button v-if="attempt && attempt.amount === amount" type="submit" :disabled="pending || disconnected" class="btn-primary">{{ pending ? 'Отправляем…' : 'Повторить ставку' }}</button>
            <button v-else type="submit" :disabled="!canSubmit" class="btn-primary">{{ pending ? 'Отправляем…' : 'Сделать ставку' }}</button>
          </div>
        </form>
      </template>

      <div v-if="host && openEnough" class="mt-4 space-y-3 border-t-2 border-dashed border-divider pt-4">
        <div v-if="auction.bids.length" class="space-y-2">
          <p class="font-bold">Принятые ставки</p>
            <ul class="max-h-64 space-y-1.5 overflow-y-auto">
            <li v-for="entry in auction.bids" :key="entry.id" class="flex flex-wrap items-center justify-between gap-2 break-words rounded-control border-2 border-divider bg-surface px-3 py-2 text-sm">
              <span class="flex min-w-0 items-center gap-2 break-words font-semibold">
                <PlayerAvatar :avatar="entry.playerAvatar" :name="entry.playerName" size="sm" />
                <span class="min-w-0 break-words">{{ entry.playerName }}</span>
              </span>
              <span class="shrink-0 font-bold tabular-nums">{{ entry.amount }} баллов</span>
            </li>
          </ul>
        </div>
        <p v-else class="text-sm text-muted">Принятых ставок нет.</p>
        <button v-if="!confirmClose" type="button" class="btn-danger" :disabled="pending || disconnected" @click="confirmClose = true">Завершить торги</button>
        <div v-else role="group" aria-label="Подтверждение завершения торгов" class="rounded-control border-2 border-danger/40 bg-red-50 p-4">
          <p v-if="leadingBid" class="text-sm leading-6">Завершить торги? Победитель — <strong class="break-words">{{ leadingBid.playerName }}</strong> с наибольшей ставкой <strong>{{ leadingBid.amount }}</strong> баллов, с него спишется эта сумма. Отменить результат нельзя.</p>
          <p v-else class="text-sm leading-6">Завершить торги? Ставок нет — лот будет пропущен, баллы ни с кого не спишутся.</p>
          <div class="mt-3 flex flex-wrap gap-2">
            <button type="button" class="btn-danger-solid" :disabled="pending || disconnected" @click="close">{{ pending ? 'Завершаем…' : leadingBid ? 'Завершить и списать' : 'Пропустить лот' }}</button>
            <button type="button" class="btn-ghost" :disabled="pending" @click="confirmClose = false">Отмена</button>
          </div>
        </div>
      </div>

      <div v-if="auction.phase === 'RESULT'" class="mt-4 rounded-control border-2 border-divider bg-raised p-4" role="status">
        <template v-if="auction.winnerName">
          <div class="flex flex-wrap items-center gap-2.5">
            <PlayerAvatar :avatar="auction.winnerAvatar" :name="auction.winnerName" size="lg" highlight />
            <p class="break-words text-lg">Победитель: <strong>{{ auction.winnerName }}</strong></p>
          </div>
          <p v-if="auction.winningBid !== null" class="mt-1 text-sm">Оплачено: <strong>{{ auction.winningBid }}</strong> баллов</p>
          <p class="mt-1 break-words text-sm">Награда: {{ auction.lot.reward || 'не указана' }}</p>
          <p v-if="!host && auction.viewerId && auction.winnerId === auction.viewerId" class="mt-2 font-bold text-sage-700">✓ Вы победили в этом лоте.</p>
          <p v-else-if="!host && auction.myBid !== null" class="mt-2 text-muted">✕ Ваша ставка не победила.</p>
        </template>
        <p v-else>Ставок не было — лот пропущен.</p>
      </div>
    </template>
  </section>
</template>
