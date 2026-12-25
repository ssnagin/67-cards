<script setup lang="ts">
// Панель рулетки для ведущего и игроков: поллинг состояния раунда раз в секунду,
// ставка-команда с commandId (переживает перезагрузку вкладки через sessionStorage)
// и отложенный показ результата — сервер уже решил исход, клиент лишь ждёт конца анимации колеса.
import RouletteWheel from '~/components/lobby/RouletteWheel.vue'
import StatusBadge from '~/components/ui/StatusBadge.vue'
import NumberInput from '~/components/ui/NumberInput.vue'
import { useApi } from '~/composables/api/useApi'
import { apiEndpoints, type RouletteView } from '~/utils/apiEndpoints'
const props = defineProps<{ sessionId: string; host?: boolean; display?: boolean; token?: string; disconnected?: boolean }>()
const emit = defineEmits<{ revealed: [value: boolean] }>()
const api = useApi()
const state = ref<RouletteView>()
const error = ref('')
const busy = ref(false)
const confirmClose = ref(false)
const resultRevealed = ref(false)
let revealTimer: ReturnType<typeof setTimeout> | undefined
function setRevealed(value: boolean) {
  resultRevealed.value = value
  emit('revealed', value)
}
// Балансы и итоги раунда показываем только когда шарик доехал до сектора — так же, как статус панели.
watch(() => state.value?.result, result => {
  clearTimeout(revealTimer)
  setRevealed(false)
  if (result === null || result === undefined) return
  if (window.matchMedia('(prefers-reduced-motion: reduce)').matches) setRevealed(true)
  else revealTimer = setTimeout(() => setRevealed(true), 5800)
})
const kind = ref('RED')
const number = ref<number | null>(null)
const amount = ref(1)
const now = ref(Date.now())
const clockOffset = ref(0)
// Красные номера европейской рулетки (зеро — зелёное, в этот набор не входит).
const red = new Set([1,3,5,7,9,12,14,16,18,19,21,23,25,27,30,32,34,36])
const resultLabel = computed(() => state.value?.result == null ? '' : `${state.value.result} · ${state.value.result === 0 ? 'зеро' : red.has(state.value.result) ? 'красное' : 'чёрное'}`)
const pendingKey = `67cards:roulette:pending:${props.sessionId}`
type Bet = { roundId: string; commandId: string; kind: string; number: number | null; amount: number }
const pending = ref<Bet | null>(null)
let timer: ReturnType<typeof setTimeout> | undefined, clock: ReturnType<typeof setInterval> | undefined
// stopped — панель размонтирована; generation — счётчик поколений запросов:
// ответ, вернувшийся после нового refresh() или submit(), игнорируется как устаревший.
let stopped = false, generation = 0
const seconds = computed(() => state.value ? Math.max(0, Math.ceil((Date.parse(state.value.deadline) - now.value - clockOffset.value) / 1000)) : 0)
/** Опрос состояния рулетки; сам себя перепланирует раз в секунду. Смена раунда сбрасывает сумму ставки на минимальную. */
async function refresh() {
  const request = ++generation
  try {
    const result = props.host ? await api.request(apiEndpoints.sessions.roulette(props.sessionId)) : await api.request(apiEndpoints.lobby.roulette(props.sessionId), { headers: { 'X-Player-Token': props.token ?? '' } })
    if (stopped || request !== generation) return
    if (!state.value || state.value.roundId !== result.roundId) amount.value = result.minBet
    state.value = result; clockOffset.value = Date.parse(result.serverNow) - Date.now(); error.value = ''
    if (pending.value && pending.value.roundId !== result.roundId) { pending.value = null; sessionStorage.removeItem(pendingKey) }
  } catch { if (!stopped && request === generation) error.value = 'Не удалось обновить рулетку. Проверяем соединение…' }
  finally { if (!stopped && request === generation) timer = setTimeout(refresh, 1000) }
}
/**
 * Отправка ставки. Ставка — это команда с commandId: она сохраняется в sessionStorage
 * до подтверждения сервером и переживает перезагрузку вкладки, поэтому повторная отправка
 * не удваивает ставку (сервер дедуплицирует по commandId). 4xx кроме 408/429 — окончательный
 * отказ (ставке места нет), команду сбрасываем; 408/429 и сетевые ошибки — исход неясен,
 * команду храним для повтора.
 */
async function submit() {
  if (!state.value || busy.value || props.disconnected) return
  const bet = pending.value ?? { roundId: state.value.roundId, commandId: crypto.randomUUID(), kind: kind.value, number: kind.value === 'NUMBER' ? number.value : null, amount: amount.value }
  if (bet.kind === 'NUMBER' && (bet.number === null || bet.number < 0 || bet.number > 36)) { error.value = 'Выберите число.'; return }
  pending.value = bet; sessionStorage.setItem(pendingKey, JSON.stringify(bet)); busy.value = true; generation++; clearTimeout(timer)
  try { state.value = await api.request(apiEndpoints.lobby.rouletteBet(props.sessionId), { body: bet, headers: { 'X-Player-Token': props.token ?? '' } }); pending.value = null; sessionStorage.removeItem(pendingKey); error.value = '' }
  catch (failure) { const status = (failure as { statusCode?: number }).statusCode; if (status && status >= 400 && status < 500 && status !== 408 && status !== 429) { pending.value = null; sessionStorage.removeItem(pendingKey) }; error.value = (failure as { data?: { message?: string } }).data?.message || 'Ставка не подтверждена. Повторите запрос.' }
  finally { busy.value = false; clearTimeout(timer); void refresh() }
}
/** Ведущий закрывает приём ставок: поллинг гасится (clearTimeout), состояние перечитывается сразу. */
async function closeBetting() {
  if (!state.value || busy.value || props.disconnected) return
  busy.value = true
  try { await api.request(apiEndpoints.sessions.closeRound(props.sessionId), { body: { roundId: state.value.roundId } }); confirmClose.value = false; clearTimeout(timer); await refresh() }
  catch { error.value = 'Не удалось закрыть приём ставок.' }
  finally { busy.value = false }
}
// Восстанавливаем неподтверждённую ставку-команду из sessionStorage (пережила перезагрузку вкладки);
// битый JSON молча выбрасываем. Часы на 500 мс нужны только для локального отсчёта до deadline.
onMounted(() => { try { pending.value = JSON.parse(sessionStorage.getItem(pendingKey) ?? 'null') } catch { sessionStorage.removeItem(pendingKey) }; clock = setInterval(() => { now.value = Date.now() }, 500); void refresh() })
// emit('revealed', false) — сообщаем родителю, что анимация не завершена, чтобы он не держал устаревшее состояние раскрытия.
onBeforeUnmount(() => { stopped = true; generation++; clearTimeout(timer); clearTimeout(revealTimer); clearInterval(clock); emit('revealed', false) })
</script>
<template>
  <section class="retro-panel max-sm:text-center" aria-label="Рулетка">
    <div class="flex flex-wrap items-center justify-between gap-2 max-sm:justify-center">
      <h2 class="heading-display text-xl">Рулетка</h2>
      <StatusBadge tone="sage">{{ state?.phase === 'RESULT' ? 'Результат' : state?.phase === 'PREPARING' ? 'Отсчёт' : 'Приём ставок' }}</StatusBadge>
    </div>
    <p v-if="error" role="alert" class="mt-3 rounded-control border-2 border-danger/40 bg-red-50 px-3 py-2 text-sm font-semibold text-danger">{{ error }}</p>
    <p v-if="!state" class="mt-3 flex items-center gap-2 text-muted" role="status"><span class="skeleton h-4 w-4 !rounded-full" /> Загружаем рулетку…</p>
    <template v-else>
      <div class="mt-2"><RouletteWheel :result="state.result" /></div>
      <p class="mt-3 text-center text-lg font-semibold" role="status">{{ state.phase === 'RESULT' ? (resultRevealed ? `Выпало: ${resultLabel}` : 'Колесо вращается…') : state.phase === 'PREPARING' ? 'Приготовьтесь к ставкам' : `Приём ставок: примерно ${seconds} сек.` }}</p>
      <div v-if="host && !display && state.phase === 'OPEN'" class="mt-4">
        <button v-if="!confirmClose" type="button" class="btn-danger" :disabled="busy || disconnected" @click="confirmClose = true">Завершить приём ставок</button>
        <div v-else class="rounded-control border-2 border-danger/40 bg-red-50 p-4" role="group" aria-label="Подтверждение закрытия ставок">
          <p class="text-sm font-semibold">Закрыть ставки и запустить рулетку? Изменить принятые ставки будет нельзя.</p>
          <div class="mt-3 flex flex-wrap gap-2">
            <button type="button" class="btn-danger-solid" :disabled="busy || disconnected" @click="closeBetting">{{ busy ? 'Закрываем…' : 'Закрыть ставки' }}</button>
            <button type="button" class="btn-ghost" :disabled="busy" @click="confirmClose = false">Отмена</button>
          </div>
        </div>
      </div>
      <template v-if="!host && state.phase === 'OPEN'">
        <p class="mt-2 text-center text-sm font-semibold text-muted">Доступно: <strong class="text-content">{{ state.availableBalance }}</strong> · ставка от {{ state.minBet }} до вашего баланса</p>
        <div class="mt-4 grid grid-cols-6 gap-1.5" role="group" aria-label="Ставка на число">
          <button
            v-for="n in 37"
            :key="n"
            type="button"
            class="min-h-11 rounded-control border-2 border-transparent px-1 font-display text-sm text-white shadow-retro-sm transition-all duration-150 hover:-translate-y-0.5 hover:shadow-retro focus-visible:outline focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-focus disabled:pointer-events-none disabled:opacity-50"
            :class="[n === 1 ? 'bg-sage-600' : red.has(n-1) ? 'bg-terracotta-500' : 'bg-navy-700', kind === 'NUMBER' && number === n-1 ? '!border-peach-200 ring-2 ring-navy-700 ring-offset-2 ring-offset-surface' : '']"
            :aria-pressed="kind === 'NUMBER' && number === n-1"
            :disabled="busy || !!pending || disconnected"
            @click="kind = 'NUMBER'; number = n-1"
          >{{ n-1 }}{{ kind === 'NUMBER' && number === n-1 ? ' ✓' : '' }}</button>
        </div>
        <div class="mt-3 flex flex-wrap gap-2">
          <button
            v-for="item in [{ id:'RED', label:'Красное' },{ id:'BLACK', label:'Чёрное' },{ id:'EVEN', label:'Чётное' },{ id:'ODD', label:'Нечётное' }]"
            :key="item.id"
            type="button"
            class="min-h-11 rounded-control border-2 px-3 text-sm font-semibold transition-all duration-150 hover:-translate-y-0.5 focus-visible:outline focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-focus disabled:pointer-events-none disabled:opacity-50"
            :class="kind === item.id ? 'border-navy-600 bg-navy-600 text-peach-100 shadow-retro-sm' : 'border-divider bg-surface hover:bg-peach-100'"
            :aria-pressed="kind === item.id"
            :disabled="busy || !!pending || disconnected"
            @click="kind = item.id; number = null"
          >{{ item.label }}{{ kind === item.id ? ' ✓' : '' }}</button>
        </div>
        <form class="mt-4 flex flex-wrap items-end gap-3 max-sm:items-center max-sm:justify-center" @submit.prevent="submit">
          <label class="text-sm font-semibold">Сумма<NumberInput v-model.number="amount" class="mt-1" :min="state.minBet" :max="state.availableBalance ?? undefined" required :disabled="busy || !!pending" /></label>
          <button type="submit" class="btn-primary" :disabled="busy || disconnected">{{ pending ? 'Повторить отправку' : 'Поставить' }}</button>
        </form>
      </template>
      <div v-if="!host && pending && state.phase !== 'OPEN'" class="mt-3 rounded-control border-2 border-orange-300 bg-orange-50 p-3" role="status">
        <p class="text-sm font-semibold text-orange-800">Проверим, была ли принята последняя ставка.</p>
        <button type="button" class="btn-secondary mt-2" :disabled="busy || disconnected" @click="submit">Проверить ставку</button>
      </div>
      <p v-if="!host && state.phase === 'RESULT' && resultRevealed" class="mt-3 rounded-control border-2 border-divider bg-raised px-3 py-2 text-center text-lg font-bold" role="status">{{ state.change && state.change > 0 ? '+' : '' }}{{ state.change ?? 0 }} баллов · баланс {{ state.availableBalance }}</p>
      <p v-if="!host && state.bets.length" class="mt-4 text-sm leading-6 text-muted">Принято ставок: {{ state.bets.length }} · {{ state.bets.map(bet => `${bet.kind === 'NUMBER' ? `Число ${bet.number}` : ({ RED: 'Красное', BLACK: 'Чёрное', EVEN: 'Чётное', ODD: 'Нечётное' } as Record<string, string>)[bet.kind]}: ${bet.amount}`).join(', ') }}</p>
    </template>
  </section>
</template>
