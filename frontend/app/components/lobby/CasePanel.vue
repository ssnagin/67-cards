<script setup lang="ts">
import SkinReel from '~/components/lobby/SkinReel.vue'
import { CASE_REEL_DURATION_MS, caseReelItems } from '~/utils/content/case-reel.mjs'
import PlayerAvatar from '~/components/ui/PlayerAvatar.vue'
import { useApi } from '~/composables/api/useApi'
import { apiEndpoints, type CaseView, type CaseResultView, type CaseSectorView } from '~/utils/apiEndpoints'

// Панель кейса в лобби: поллинг состояния (1 с), запуск ведущим, отложенное
// раскрытие уже вычисленного сервером результата на время анимации ленты.
// Баллы и баланс меняются на сервере сразу — клиент лишь откладывает показ.
const props = defineProps<{ sessionId: string; host?: boolean; display?: boolean; token?: string; disconnected?: boolean }>()
const emit = defineEmits<{ revealed: [value: boolean] }>()
const api = useApi()
const state = ref<CaseView>()
const error = ref('')
const busy = ref(false)
const confirmSpin = ref(false)
const revealed = ref(false)
const now = ref(Date.now())
const clockOffset = ref(0)
let revealTimer: ReturnType<typeof setTimeout> | undefined
let timer: ReturnType<typeof setTimeout> | undefined
let clock: ReturnType<typeof setInterval> | undefined
// stopped — запрет применять ответы после размонтирования; generation обесценивает
// летящие ответы поллинга и запуска, приехшие из прошлого раунда.
let stopped = false
let generation = 0

// Сервер уже сохранил результат броска; клиент лишь откладывает его показ на время
// короткой анимации ленты (CASE_REEL_DURATION_MS), чтобы «кручение» не подделывало исход.
watch(() => state.value?.roundId && state.value.phase === 'RESULT' ? state.value.roundId : null, roundId => {
  clearTimeout(revealTimer)
  revealed.value = false
  if (!roundId) return
  // При prefers-reduced-motion или когда показывать нечего (нет результатов) — раскрываем сразу.
  if (window.matchMedia('(prefers-reduced-motion: reduce)').matches || !(props.host ? state.value?.results.length : state.value?.myResult)) revealed.value = true
  else revealTimer = setTimeout(() => { revealed.value = true }, CASE_REEL_DURATION_MS)
})
watch(revealed, value => emit('revealed', value), { immediate: true })
const selectedResult = computed(() => props.host || props.display ? state.value?.results[0] : state.value?.myResult)
const reelItems = computed(() => caseReelItems(state.value?.sectors ?? []))
const countdown = computed(() => state.value ? Math.max(0, Math.ceil((Date.parse(state.value.opensAt) - now.value - clockOffset.value) / 1000)) : 0)
function effectLabel(item: Pick<CaseSectorView, 'kind' | 'amount' | 'minPercent' | 'maxPercent'>) {
  if (item.kind === 'PERCENT') return `${item.minPercent}…${item.maxPercent}% от баланса`
  const amount = item.amount ?? 0
  return amount === 0 ? 'без изменения баллов' : `${amount > 0 ? '+' : ''}${amount} баллов`
}
function resultEffect(result: CaseResultView) {
  if (result.kind === 'PERCENT') return `${result.percent! > 0 ? '+' : ''}${result.percent}% от баланса (${result.baseAmount > 0 ? '+' : ''}${result.baseAmount})`
  return `${result.amount! > 0 ? '+' : ''}${result.amount} баллов`
}
function signed(value: number) { return `${value > 0 ? '+' : value === 0 ? '±' : ''}${value}` }
async function refresh() {
  const request = ++generation
  try {
    const result = props.host
      ? await api.request(apiEndpoints.sessions.case(props.sessionId))
      : await api.request(apiEndpoints.lobby.case(props.sessionId), { headers: { 'X-Player-Token': props.token ?? '' } })
    if (stopped || request !== generation) return
    state.value = result
    clockOffset.value = Date.parse(result.serverNow) - Date.now()
    error.value = ''
  } catch { if (!stopped && request === generation) error.value = 'Не удалось обновить кейс. Проверяем соединение…' }
  finally { if (!stopped && request === generation) timer = setTimeout(refresh, 1000) }
}
async function spin() {
  if (!state.value || busy.value || props.disconnected) return
  busy.value = true
  generation++
  clearTimeout(timer)
  try {
    state.value = await api.request(apiEndpoints.sessions.caseSpin(props.sessionId), { body: { roundId: state.value.roundId } })
    confirmSpin.value = false
    error.value = ''
  } catch (failure) {
    error.value = (failure as { data?: { message?: string } }).data?.message || 'Не удалось запустить кейс. Обновите состояние и повторите.'
  } finally { busy.value = false; clearTimeout(timer); void refresh() }
}
onMounted(() => { clock = setInterval(() => { now.value = Date.now() }, 250); void refresh() })
onBeforeUnmount(() => { stopped = true; generation++; clearTimeout(timer); clearTimeout(revealTimer); clearInterval(clock) })
</script>

<template>
  <section class="retro-panel max-sm:text-center" aria-label="Кейс">
    <h2 class="heading-display break-words text-xl">{{ state?.stageTitle || 'Кейс' }}</h2>
    <p v-if="error" role="alert" class="mt-3 rounded-control border-2 border-danger/40 bg-red-50 px-3 py-2 text-sm font-semibold text-danger">{{ error }}</p>
    <p v-if="!state" class="mt-3 text-muted" role="status">Загружаем кейс…</p>
    <template v-else>
      <p v-if="disconnected" class="mt-3 rounded-control border-2 border-orange-300 bg-orange-50 px-3 py-2 text-sm font-semibold text-orange-800" role="status">Связь потеряна. Данные могут устареть.</p>
      <p v-if="state.phase === 'RESULT' && selectedResult && (host || display)" class="mt-3 flex items-center gap-2 text-sm font-semibold text-muted">
        <PlayerAvatar :avatar="selectedResult.playerAvatar" :name="selectedResult.playerName" size="sm" highlight />
        <span>Лента игрока: {{ selectedResult.playerName }}</span>
      </p>
      <SkinReel class="mt-3" :items="reelItems" :result-id="state.phase === 'RESULT' ? selectedResult?.sectorId : null" />
      <template v-if="state.phase !== 'RESULT'">
        <p v-if="state.launchMode === 'HOST'" class="mt-3 text-lg" role="status">{{ host ? 'Игроки готовы. Запустите кейс, когда будете готовы.' : 'Ведущий запускает кейс…' }}</p>
        <p v-else class="mt-3 text-lg" role="status">{{ countdown > 0 ? `Кейс запустится через ${countdown} сек.` : 'Запускаем кейс…' }}</p>
        <div v-if="host && !display && state.launchMode === 'HOST'" class="mt-3">
          <UButton v-if="!confirmSpin" :disabled="busy || disconnected" @click="confirmSpin = true">Запустить кейс</UButton>
          <div v-else class="rounded-control border-2 border-divider bg-raised p-4" role="group" aria-label="Подтверждение запуска кейса">
            <p>Запустить кейс? Каждый игрок получит свой случайный сектор, баллы изменятся без возможности отмены.</p>
            <UButton class="mt-2" :disabled="busy || disconnected" @click="spin">{{ busy ? 'Запускаем…' : 'Запустить' }}</UButton>
            <UButton class="mt-2" variant="ghost" :disabled="busy" @click="confirmSpin = false">Отмена</UButton>
          </div>
        </div>
        <div class="mt-4">
          <h3 class="text-sm font-semibold text-muted">Возможные секторы</h3>
          <ul class="mt-2 grid gap-2 sm:grid-cols-2">
            <li v-for="sector in state.sectors" :key="sector.id" class="flex flex-wrap justify-between gap-2 rounded-control bg-raised p-3">
              <span class="min-w-0 break-words">{{ sector.title }}</span>
              <span class="shrink-0 tabular-nums text-muted">{{ effectLabel(sector) }}</span>
            </li>
          </ul>
        </div>
      </template>
      <template v-else>
        <div v-if="!revealed" class="mt-2 flex flex-col items-center" role="status">
          <p class="text-lg">Кейс крутится…</p>
        </div>
        <div v-else class="case-reveal" role="status" aria-label="Результат кейса">
          <template v-if="host || display">
            <p v-if="!state.results.length" class="mt-3 text-muted">Нет результатов: в раунде не было активных игроков.</p>
            <ul v-else class="mt-4 space-y-2">
              <li v-for="result in state.results" :key="result.playerId" class="rounded-control border-2 border-divider bg-raised p-3">
                <div class="flex flex-wrap items-center gap-2">
                  <PlayerAvatar :avatar="result.playerAvatar" :name="result.playerName" size="md" highlight />
                  <p class="break-words font-semibold">{{ result.playerName }} — {{ result.sectorTitle }}</p>
                </div>
                <p class="mt-1">Эффект: {{ resultEffect(result) }}</p>
                <p class="mt-1">Изменение: <span class="tabular-nums">{{ signed(result.change) }} баллов</span><span v-if="result.change !== result.baseAmount" class="text-muted"> (с учётом модификатора)</span> · баланс {{ result.balance }}</p>
              </li>
            </ul>
          </template>
          <template v-else-if="state.myResult">
            <div class="mt-4 flex items-center justify-center gap-2">
              <PlayerAvatar :avatar="state.myResult.playerAvatar" :name="state.myResult.playerName" size="md" highlight />
              <p class="text-lg font-semibold break-words">Вам выпало: {{ state.myResult.sectorTitle }}</p>
            </div>
            <p class="mt-1">Эффект: {{ resultEffect(state.myResult) }}</p>
            <p class="mt-1 text-lg">Изменение: {{ signed(state.myResult.change) }} баллов<span v-if="state.myResult.change !== state.myResult.baseAmount" class="text-muted"> (с учётом модификатора)</span> · баланс {{ state.myResult.balance }}</p>
          </template>
          <p v-else class="mt-3 text-muted">Результат для вас не сохранён.</p>
        </div>
      </template>
    </template>
  </section>
</template>

<style scoped>
/* Result cards appear right after the box opens; the motion only reinforces the already stored outcome. */
.case-reveal { animation: case-reveal-in 320ms ease-out both; }
@keyframes case-reveal-in { from { opacity: 0; transform: translateY(0.35rem); } to { opacity: 1; transform: translateY(0); } }
@media (prefers-reduced-motion: reduce) { .case-reveal { animation: none; } }
</style>
