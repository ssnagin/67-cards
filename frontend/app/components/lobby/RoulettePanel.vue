<script setup lang="ts">
import RouletteWheel from '~/components/lobby/RouletteWheel.vue'
import { useApi } from '~/composables/api/useApi'
import { apiEndpoints, type RouletteView } from '~/utils/apiEndpoints'
const props = defineProps<{ sessionId: string; host?: boolean; display?: boolean; token?: string; disconnected?: boolean }>()
const api = useApi()
const state = ref<RouletteView>()
const error = ref('')
const busy = ref(false)
const confirmClose = ref(false)
const resultRevealed = ref(false)
let revealTimer: ReturnType<typeof setTimeout> | undefined
watch(() => state.value?.result, result => {
  clearTimeout(revealTimer)
  resultRevealed.value = false
  if (result === null || result === undefined) return
  if (window.matchMedia('(prefers-reduced-motion: reduce)').matches) resultRevealed.value = true
  else revealTimer = setTimeout(() => { resultRevealed.value = true }, 5800)
})
const kind = ref('RED')
const number = ref<number | null>(null)
const amount = ref(1)
const now = ref(Date.now())
const clockOffset = ref(0)
const red = new Set([1,3,5,7,9,12,14,16,18,19,21,23,25,27,30,32,34,36])
const resultLabel = computed(() => state.value?.result == null ? '' : `${state.value.result} · ${state.value.result === 0 ? 'зеро' : red.has(state.value.result) ? 'красное' : 'чёрное'}`)
const pendingKey = `67cards:roulette:pending:${props.sessionId}`
type Bet = { roundId: string; commandId: string; kind: string; number: number | null; amount: number }
const pending = ref<Bet | null>(null)
let timer: ReturnType<typeof setTimeout> | undefined, clock: ReturnType<typeof setInterval> | undefined
let stopped = false, generation = 0
const seconds = computed(() => state.value ? Math.max(0, Math.ceil((Date.parse(state.value.deadline) - now.value - clockOffset.value) / 1000)) : 0)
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
async function submit() {
  if (!state.value || busy.value || props.disconnected) return
  const bet = pending.value ?? { roundId: state.value.roundId, commandId: crypto.randomUUID(), kind: kind.value, number: kind.value === 'NUMBER' ? number.value : null, amount: amount.value }
  if (bet.kind === 'NUMBER' && (bet.number === null || bet.number < 0 || bet.number > 36)) { error.value = 'Выберите число.'; return }
  pending.value = bet; sessionStorage.setItem(pendingKey, JSON.stringify(bet)); busy.value = true; generation++; clearTimeout(timer)
  try { state.value = await api.request(apiEndpoints.lobby.rouletteBet(props.sessionId), { body: bet, headers: { 'X-Player-Token': props.token ?? '' } }); pending.value = null; sessionStorage.removeItem(pendingKey); error.value = '' }
  catch (failure) { const status = (failure as { statusCode?: number }).statusCode; if (status && status >= 400 && status < 500 && status !== 408 && status !== 429) { pending.value = null; sessionStorage.removeItem(pendingKey) }; error.value = (failure as { data?: { message?: string } }).data?.message || 'Ставка не подтверждена. Повторите запрос.' }
  finally { busy.value = false; clearTimeout(timer); void refresh() }
}
async function closeBetting() {
  if (!state.value || busy.value || props.disconnected) return
  busy.value = true
  try { await api.request(apiEndpoints.sessions.closeRound(props.sessionId), { body: { roundId: state.value.roundId } }); confirmClose.value = false; clearTimeout(timer); await refresh() }
  catch { error.value = 'Не удалось закрыть приём ставок.' }
  finally { busy.value = false }
}
onMounted(() => { try { pending.value = JSON.parse(sessionStorage.getItem(pendingKey) ?? 'null') } catch { sessionStorage.removeItem(pendingKey) }; clock = setInterval(() => { now.value = Date.now() }, 500); void refresh() })
onBeforeUnmount(() => { stopped = true; generation++; clearTimeout(timer); clearTimeout(revealTimer); clearInterval(clock) })
</script>
<template>
  <section class="rounded-control bg-surface p-5" aria-label="Рулетка">
    <h2 class="text-xl font-semibold">Рулетка</h2>
    <p v-if="error" role="alert" class="mt-2 text-danger">{{ error }}</p>
    <p v-if="!state" class="mt-3 text-muted" role="status">Загружаем рулетку…</p>
    <template v-else>
      <RouletteWheel :result="state.result" />
      <p class="mt-3 text-lg" role="status">{{ state.phase === 'RESULT' ? (resultRevealed ? `Выпало: ${resultLabel}` : 'Колесо вращается…') : state.phase === 'PREPARING' ? 'Приготовьтесь к ставкам' : `Приём ставок: примерно ${seconds} сек.` }}</p>
      <div v-if="host && !display && state.phase === 'OPEN'" class="mt-3"><UButton v-if="!confirmClose" color="red" variant="outline" :disabled="busy || disconnected" @click="confirmClose = true">Завершить приём ставок</UButton><div v-else role="group" aria-label="Подтверждение закрытия ставок"><p>Закрыть ставки и запустить рулетку? Изменить принятые ставки будет нельзя.</p><UButton color="red" :disabled="busy || disconnected" @click="closeBetting">Закрыть ставки</UButton><UButton variant="ghost" @click="confirmClose = false">Отмена</UButton></div></div>
      <template v-if="!host && state.phase === 'OPEN'">
        <p class="mt-2 text-muted">Доступно: {{ state.availableBalance }} · ставка от {{ state.minBet }} до {{ state.maxBet }}</p>
        <div class="mt-4 grid grid-cols-6 gap-1" role="group" aria-label="Ставка на число"><button v-for="n in 37" :key="n" type="button" class="min-h-11 rounded-control px-1 text-white focus-visible:outline focus-visible:outline-2 focus-visible:outline-focus" :class="n === 1 ? 'bg-green-800' : red.has(n-1) ? 'bg-red-800' : 'bg-gray-900'" :aria-pressed="kind === 'NUMBER' && number === n-1" :disabled="busy || !!pending || disconnected" @click="kind = 'NUMBER'; number = n-1">{{ n-1 }}{{ kind === 'NUMBER' && number === n-1 ? ' ✓' : '' }}</button></div>
        <div class="mt-3 flex flex-wrap gap-2"><button v-for="item in [{ id:'RED', label:'Красное' },{ id:'BLACK', label:'Чёрное' },{ id:'EVEN', label:'Чётное' },{ id:'ODD', label:'Нечётное' }]" :key="item.id" type="button" class="min-h-11 rounded-control bg-raised px-3" :aria-pressed="kind === item.id" :disabled="busy || !!pending || disconnected" @click="kind = item.id; number = null">{{ item.label }}{{ kind === item.id ? ' ✓' : '' }}</button></div>
        <form class="mt-4 flex flex-wrap items-end gap-3" @submit.prevent="submit"><label>Сумма<UInput v-model.number="amount" type="number" :min="state.minBet" :max="state.maxBet" required :disabled="busy || !!pending" /></label><UButton type="submit" :disabled="busy || disconnected">{{ pending ? 'Повторить отправку' : 'Поставить' }}</UButton></form>
      </template>
      <div v-if="!host && pending && state.phase !== 'OPEN'" class="mt-3" role="status"><p>Проверим, была ли принята последняя ставка.</p><UButton :disabled="busy || disconnected" @click="submit">Проверить ставку</UButton></div>
      <p v-if="!host && state.phase === 'RESULT' && resultRevealed" class="mt-3 text-lg" role="status">{{ state.change && state.change > 0 ? '+' : '' }}{{ state.change ?? 0 }} баллов · баланс {{ state.availableBalance }}</p>
      <p v-if="!host && state.bets.length" class="mt-4 text-sm text-muted">Принято ставок: {{ state.bets.length }} · {{ state.bets.map(bet => `${bet.kind === 'NUMBER' ? `Число ${bet.number}` : ({ RED: 'Красное', BLACK: 'Чёрное', EVEN: 'Чётное', ODD: 'Нечётное' } as Record<string, string>)[bet.kind]}: ${bet.amount}`).join(', ') }}</p>
    </template>
  </section>
</template>
