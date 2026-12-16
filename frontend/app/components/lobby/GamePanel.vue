<script setup lang="ts">
import BlocksView from '~/components/content/BlocksView.vue'
import MediaImage from '~/components/content/MediaImage.vue'
import JeopardyPanel from '~/components/lobby/JeopardyPanel.vue'
import AuctionPanel from '~/components/lobby/AuctionPanel.vue'
import RoulettePanel from '~/components/lobby/RoulettePanel.vue'
import CasePanel from '~/components/lobby/CasePanel.vue'
import AnimatedBalance from '~/components/lobby/AnimatedBalance.vue'
import { useApi } from '~/composables/api/useApi'
import { apiEndpoints, type GameView, type ScoreAdjustment } from '~/utils/apiEndpoints'
import type { ContentBlock } from '~/types/content/card'

const props = defineProps<{ sessionId: string; game: GameView; host?: boolean; token?: string; disconnected?: boolean }>()
const emit = defineEmits<{ updated: [game: GameView] }>()
const api = useApi()
const busy = ref(false)
const error = ref('')
const betA = ref(0)
const betB = ref(0)
const confirmation = ref<number | null>(null)
const selectedAnswers = ref<number[]>([])
function toggleAnswer(position: number, checked: boolean) { selectedAnswers.value = checked ? [...selectedAnswers.value, position] : selectedAnswers.value.filter(value => value !== position) }
const confirmRoundEnd = ref(false)
const adjustments = ref<ScoreAdjustment[]>([])
const adjustmentError = ref('')
const adjustmentNotice = ref('')
const adjustmentPlayer = ref('')
const adjustmentAmount = ref<number | null>(null)
const adjustmentReason = ref('')
const pendingAdjustment = ref<{ commandId: string; playerId: string; amount: number; reason: string } | null>(null)
const confirmingAdjustment = ref(false)
const adjustmentUncertain = ref(false)
const pendingKey = `67cards:pending-adjustment:${props.sessionId}`
async function loadAdjustments() {
  try { adjustments.value = await api.request(apiEndpoints.sessions.adjustments(props.sessionId)) }
  catch { adjustmentError.value = 'Не удалось загрузить журнал корректировок.' }
}
async function sendAdjustment() {
  if (!pendingAdjustment.value || busy.value || props.disconnected) return
  busy.value = true
  adjustmentError.value = ''
  sessionStorage.setItem(pendingKey, JSON.stringify(pendingAdjustment.value))
  try {
    const result = await api.request(apiEndpoints.sessions.adjust(props.sessionId), { body: pendingAdjustment.value })
    pendingAdjustment.value = null
    sessionStorage.removeItem(pendingKey)
    adjustmentUncertain.value = false
    confirmingAdjustment.value = false
    adjustmentAmount.value = null
    adjustmentReason.value = ''
    adjustmentNotice.value = 'Корректировка сохранена.'
    emit('updated', result)
    await loadAdjustments()
  } catch (failure) {
    const response = failure as { statusCode?: number; status?: number; data?: { message?: string } }
    const status = response.statusCode ?? response.status
    // A timeout or server error may have occurred after commit, so keep the same command for retry.
    adjustmentUncertain.value = status === 409 ? false : adjustmentUncertain.value || !status || status >= 500
    if (!adjustmentUncertain.value) sessionStorage.removeItem(pendingKey)
    adjustmentError.value = response.data?.message || 'Не удалось подтвердить корректировку. Повторите тот же запрос.'
  } finally { busy.value = false }
}
function prepareAdjustment() {
  if (!adjustmentPlayer.value || !adjustmentAmount.value || !Number.isInteger(adjustmentAmount.value) || Math.abs(adjustmentAmount.value) > 1000000000 || !adjustmentReason.value.trim()) return
  pendingAdjustment.value = { commandId: crypto.randomUUID(), playerId: adjustmentPlayer.value, amount: adjustmentAmount.value, reason: adjustmentReason.value.trim() }
  confirmingAdjustment.value = true
  adjustmentNotice.value = ''
}
const now = ref(Date.now())
const clockOffset = ref(0)
let clock: ReturnType<typeof setInterval> | undefined
let openTimer: ReturnType<typeof setTimeout> | undefined
let fetchingOpen = false
let disposed = false
let generation = 0
const seconds = computed(() => props.game.deadline ? Math.max(0, Math.ceil((Date.parse(props.game.deadline) - now.value - clockOffset.value) / 1000)) : 0)
const countdown = computed(() => props.game.opensAt ? Math.max(0, Math.ceil((Date.parse(props.game.opensAt) - now.value - clockOffset.value) / 1000)) : 0)
const accepting = computed(() => props.game.phase === 'OPEN' || (props.game.phase === 'PREPARING' && countdown.value === 0))
watch(() => props.game.serverNow, value => { clockOffset.value = Date.parse(value) - Date.now() }, { immediate: true })
const blocks = computed(() => Array.isArray(props.game.question) ? props.game.question as ContentBlock[] : [])
watch(() => props.game.roundId, () => { selectedAnswers.value = []; generation++; error.value = ''; confirmation.value = null; confirmRoundEnd.value = false; betA.value = props.game.betA; betB.value = props.game.betB }, { immediate: true })
async function fetchAtStart() {
  if (fetchingOpen || disposed || props.game.phase !== 'PREPARING' || countdown.value > 0 || props.disconnected) return
  const roundId = props.game.roundId
  fetchingOpen = true
  try {
    const result = props.host
      ? await api.request(apiEndpoints.sessions.game(props.sessionId))
      : await api.request(apiEndpoints.lobby.game(props.sessionId), { headers: { 'X-Player-Token': props.token ?? '' } })
    if (disposed || props.game.roundId !== roundId) return
    // A periodic poll can return an older PREPARING snapshot after another request already opened the question.
    const stale = result.phase === 'PREPARING' && props.game.phase !== 'PREPARING'
    if (!stale) {
      error.value = ''
      emit('updated', result)
    }
    if (result.phase === 'PREPARING' && !stale) openTimer = setTimeout(() => { void fetchAtStart() }, 150)
  } catch {
    if (!disposed && props.game.roundId === roundId) { error.value = 'Не удалось получить вопрос. Повторяем подключение.'; openTimer = setTimeout(() => { void fetchAtStart() }, 1000) }
  } finally { fetchingOpen = false }
}
watch([() => props.game.phase, countdown, () => props.disconnected], () => {
  if (props.game.phase === 'PREPARING' && countdown.value === 0 && !props.disconnected) void fetchAtStart()
}, { immediate: true })
// Sub-second refresh prevents a one-second round from ending before controls unlock.
onMounted(() => {
  if (props.host) {
    try {
      const saved = sessionStorage.getItem(pendingKey)
      if (saved) { pendingAdjustment.value = JSON.parse(saved); confirmingAdjustment.value = true; adjustmentUncertain.value = true; adjustmentError.value = 'Предыдущий запрос не подтверждён. Повторите его, чтобы узнать результат.' }
    } catch { sessionStorage.removeItem(pendingKey) }
    void loadAdjustments()
  }
  clock = setInterval(() => { now.value = Date.now() }, 50) })
onBeforeUnmount(() => { disposed = true; generation++; clearInterval(clock); clearTimeout(openTimer) })
async function action(kind: 'answer' | 'bet' | 'next' | 'close' | 'resolve', option = 0, amount = 0) {
  const roundId = props.game.roundId
  if (!roundId || busy.value || props.disconnected) return
  const current = generation
  busy.value = true
  error.value = ''
  try {
    const headers = { 'X-Player-Token': props.token ?? '' }
    let result: GameView
    if (kind === 'answer') result = await api.request(apiEndpoints.lobby.answer(props.sessionId), { body: props.game.answerRule === 'ALL' ? { roundId, options: selectedAnswers.value } : { roundId, option }, headers })
    else if (kind === 'bet') result = await api.request(apiEndpoints.lobby.bet(props.sessionId), { body: { roundId, outcome: option, amount, expectedRevision: option === 0 ? props.game.betRevisionA : props.game.betRevisionB }, headers })
    else if (kind === 'next') result = await api.request(apiEndpoints.sessions.next(props.sessionId), { body: { roundId } })
    else if (kind === 'close') result = await api.request(apiEndpoints.sessions.closeRound(props.sessionId), { body: { roundId } })
    else result = await api.request(apiEndpoints.sessions.resolve(props.sessionId), { body: { roundId, option } })
    if (current === generation) { confirmation.value = null; confirmRoundEnd.value = false; emit('updated', result) }
  } catch (failure) {
    if (current === generation) error.value = (failure as { data?: { message?: string } }).data?.message || 'Не удалось подтвердить действие. Проверьте соединение и повторите.'
  } finally { busy.value = false }
}
</script>

<template>
  <section class="my-6 space-y-4" aria-label="Игровая сессия">
    <p v-if="disconnected" class="text-warning" role="status">Связь потеряна. Данные могут устареть; действия временно недоступны.</p>
    <p v-if="error" class="text-danger" role="alert">{{ error }}</p>
    <section v-if="game.leaderDraw" :key="game.roundId ?? 'draw'" class="draw-result rounded-control border border-divider bg-surface p-5" aria-label="Результат броска кубика" role="status">
      <h2 class="text-xl font-semibold">Бросок для лидера</h2>
      <span class="draw-die" aria-hidden="true">{{ ['⚀', '⚁', '⚂', '⚃', '⚄', '⚅'][game.leaderDraw.face - 1] }}</span>
      <p class="mt-2 break-words">{{ game.leaderDraw.playerName }} · выпало {{ game.leaderDraw.face }} из {{ game.leaderDraw.sides }}</p>
      <p class="mt-2">{{ game.leaderDraw.applied ? `Баланс уменьшен: ${game.leaderDraw.balanceBefore} → ${game.leaderDraw.balanceAfter}` : `Баланс не изменился: ${game.leaderDraw.balanceAfter}` }}</p>
    </section>
    <CasePanel v-if="game.type === 'CASE' && game.roundId && game.status !== 'FINISHED'" :session-id="sessionId" :host="host" :token="token" :disconnected="disconnected" />
    <RoulettePanel v-else-if="game.type === 'ROULETTE' && game.roundId && game.status !== 'FINISHED'" :session-id="sessionId" :host="host" :token="token" :disconnected="disconnected" />
    <AuctionPanel v-else-if="game.type === 'AUCTION' && game.roundId && game.status !== 'FINISHED'" :session-id="sessionId" :host="host" :token="token" :disconnected="disconnected" />
    <JeopardyPanel v-else-if="game.type === 'JEOPARDY' && game.status !== 'FINISHED'" :session-id="sessionId" :game="game" :host="host" :token="token" :disconnected="disconnected" @updated="emit('updated', $event)" />
    <template v-if="game.status === 'FINISHED'">
      <h2 class="text-2xl font-semibold">Игра завершена</h2>
      <p v-if="game.scores.length">Победители: {{ game.scores.filter(item => item.balance === game.scores[0]?.balance).map(item => item.name).join(', ') }}</p>
      <p>Итоговый рейтинг</p>
    </template>
    <button v-else-if="(game.type === 'AUCTION' || game.type === 'ROULETTE' || game.type === 'CASE') && game.roundId && game.phase === 'RESULT' && host" type="button" class="mt-4 min-h-11 rounded-control bg-brand-primary px-4" :disabled="busy || disconnected" @click="action('next')">Далее</button>
    <template v-else-if="game.type !== 'JEOPARDY' && game.type !== 'AUCTION' && game.type !== 'ROULETTE' && game.type !== 'CASE' && game.roundId && game.phase === 'RESULT'">
      <section class="rounded-control bg-surface p-5" aria-label="Результат раунда" role="status">
        <p class="text-sm text-muted">{{ game.stageTitle }} · Результат</p>
        <h2 class="mt-3 text-xl font-semibold">{{ game.type === 'QUIZ' ? 'Ответ раскрыт' : 'Исход определён' }}</h2>
        <p class="mt-2 break-words">✓ Правильный {{ game.type === 'QUIZ' ? 'ответ' : 'исход' }} — {{ game.options.filter(option => game.correctOptions?.includes(option.position) || option.position === game.correctOption).map(option => option.text).join(', ') }}</p>
        <p v-if="!host && game.type === 'QUIZ'" class="mt-2">{{ game.chosenOption === null ? 'Вы не ответили' : (game.answerRule === 'ALL' ? JSON.stringify(game.chosenOptions?.slice().sort()) === JSON.stringify(game.correctOptions?.slice().sort()) : game.correctOptions?.includes(game.chosenOption)) ? '✓ Вы ответили верно' : '✕ Вы ответили неверно' }}</p>
        <MediaImage v-if="game.image" :path="host ? `/api/sessions/${sessionId}/game/images/${game.image.id}` : `/api/lobby/${sessionId}/game/images/${game.image.id}`" :player-token="host ? undefined : token" :alt="game.type === 'QUIZ' ? 'Изображение ответа' : 'Изображение события'" />
        <button v-if="host" type="button" class="mt-4 min-h-11 rounded-control bg-brand-primary px-4 font-semibold disabled:opacity-50" :disabled="busy || disconnected" @click="action('next')">Далее</button>
      </section>
    </template>
    <template v-else-if="game.type !== 'JEOPARDY' && game.type !== 'AUCTION' && game.type !== 'ROULETTE' && game.type !== 'CASE' && game.roundId">
      <div class="rounded-control bg-surface p-5">
        <p class="text-sm text-muted">{{ game.stageTitle }} · {{ game.type === 'QUIZ' ? 'Викторина' : 'Рынок прогнозов' }}</p>
        <p v-if="game.phase === 'PREPARING'" class="mt-3 text-muted">Вопрос появится после отсчёта.</p>
        <BlocksView v-else-if="game.type === 'QUIZ'" :blocks="blocks" emphasis class="mt-3" />
        <h2 v-else class="mt-3 break-words text-xl font-semibold">{{ game.question }}</h2>
        <MediaImage v-if="game.image && game.phase !== 'PREPARING'" :path="host ? `/api/sessions/${sessionId}/game/images/${game.image.id}` : `/api/lobby/${sessionId}/game/images/${game.image.id}`" :player-token="host ? undefined : token" :alt="game.type === 'QUIZ' ? 'Изображение ответа' : 'Изображение события'" />
        <p v-if="game.phase === 'PREPARING' && countdown > 0" class="mt-3 text-muted" role="status">Приготовьтесь: начало через {{ countdown }} сек.</p>
        <p v-else-if="accepting" class="mt-3 text-muted" role="status">До закрытия: примерно {{ seconds }} сек.</p>
        <p v-else-if="game.phase === 'AWAIT_RESULT'" class="mt-3 text-muted" role="status">Ставки закрыты. Ожидаем решение ведущего.</p>
        <p v-else class="mt-3 text-muted" role="status">Раунд завершён.</p>
        <p v-if="game.type === 'MARKET' && game.pool !== null" class="mt-2 text-sm text-muted">Банк: {{ game.pool }} баллов</p>
        <p v-if="!host && game.type === 'MARKET' && game.availableBalance !== null" class="mt-2 text-sm text-muted">Доступно для ставок: {{ game.availableBalance }} баллов</p>
        <ul class="mt-4 space-y-2">
          <li v-for="option in game.options" :key="option.position" class="rounded-control bg-raised p-3">
            <div class="flex flex-wrap items-center justify-between gap-2">
              <span class="min-w-0 break-words">{{ option.text }} <span v-if="game.phase === 'RESULT' && (game.correctOptions?.includes(option.position) || game.correctOption === option.position)" class="text-link">✓ Верный исход</span><span v-else-if="game.phase === 'RESULT' && game.chosenOption === option.position" class="text-danger">✕ Ваш ответ</span></span>
              <UCheckbox v-if="!host && game.type === 'QUIZ' && game.answerRule === 'ALL' && (game.phase === 'OPEN' || game.phase === 'PREPARING')" :model-value="selectedAnswers.includes(option.position)" :disabled="busy || disconnected || !accepting || game.chosenOption !== null" :aria-label="`Выбрать ${option.text}`" @update:model-value="toggleAnswer(option.position, $event)" />
              <button v-if="!host && game.type === 'QUIZ' && game.answerRule !== 'ALL' && (game.phase === 'OPEN' || game.phase === 'PREPARING')" type="button" class="min-h-11 rounded-control bg-brand-primary px-4 font-semibold disabled:opacity-50" :disabled="busy || disconnected || !accepting || game.chosenOption !== null" @click="action('answer', option.position)">{{ game.chosenOption === option.position ? 'Ответ принят' : 'Ответить' }}</button>
              <button v-if="host && game.type === 'MARKET' && game.phase === 'AWAIT_RESULT'" type="button" class="min-h-11 text-link underline disabled:opacity-50" :disabled="busy || disconnected" @click="confirmation = option.position">Выбрать исход</button>
            </div>
            <form v-if="!host && game.type === 'MARKET' && (game.phase === 'OPEN' || game.phase === 'PREPARING')" class="mt-3 flex flex-wrap items-end gap-2" @submit.prevent="action('bet', option.position, option.position === 0 ? betA : betB)">
              <label class="text-sm">Ставка<input v-if="option.position === 0" v-model.number="betA" type="number" min="0" :max="game.maxBet" required :disabled="busy || disconnected || (!game.allowChange && game.betA > 0)" class="ml-2 min-h-11 w-28 rounded-control border border-divider bg-canvas px-2"><input v-else v-model.number="betB" type="number" min="0" :max="game.maxBet" required :disabled="busy || disconnected || (!game.allowChange && game.betB > 0)" class="ml-2 min-h-11 w-28 rounded-control border border-divider bg-canvas px-2"></label>
              <button type="submit" :disabled="busy || disconnected || !accepting || (!game.allowChange && (option.position === 0 ? game.betA > 0 : game.betB > 0))" class="min-h-11 rounded-control bg-brand-primary px-3 disabled:opacity-50">Поставить</button>
              <span class="text-sm text-muted">Принято: {{ option.position === 0 ? game.betA : game.betB }} · от {{ game.minBet }} до {{ game.maxBet }}</span>
            </form>
          </li>
        </ul>
        <UButton v-if="!host && game.type === 'QUIZ' && game.answerRule === 'ALL' && (game.phase === 'OPEN' || game.phase === 'PREPARING')" class="mt-4" :disabled="busy || disconnected || !accepting || !selectedAnswers.length || game.chosenOption !== null" @click="action('answer')">Ответить</UButton>
        <div v-if="confirmation !== null" class="mt-4 rounded-control border border-divider p-3" role="group" aria-label="Подтвердить результат рынка">
          <p>Зафиксировать исход «{{ game.options.find(item => item.position === confirmation)?.text }}»? Расчёт изменить нельзя.</p>
          <button type="button" class="mr-4 min-h-11 text-link underline" :disabled="busy || disconnected" @click="action('resolve', confirmation)">Подтвердить</button>
          <button type="button" class="min-h-11 text-muted underline" :disabled="busy" @click="confirmation = null">Отмена</button>
        </div>
        <div v-if="host" class="mt-4 flex flex-wrap gap-3">
          <button v-if="game.phase === 'OPEN' && !confirmRoundEnd" type="button" class="min-h-11 text-link underline disabled:opacity-50" :disabled="busy || disconnected" @click="confirmRoundEnd = true">{{ game.type === 'MARKET' ? 'Закрыть приём ставок' : 'Завершить вопрос' }}</button>
          <button v-if="game.phase === 'RESULT'" type="button" class="min-h-11 rounded-control bg-brand-primary px-4 font-semibold disabled:opacity-50" :disabled="busy || disconnected" @click="action('next')">Далее</button>
        </div>
        <div v-if="host && game.phase === 'OPEN' && confirmRoundEnd" class="mt-3 rounded-control border border-divider p-3" role="group" aria-label="Подтвердить завершение раунда">
          <p>Завершить раунд сейчас? После этого игроки не смогут изменить или отправить действие.</p>
          <button type="button" :disabled="busy || disconnected" class="mr-4 min-h-11 text-link underline" @click="action('close')">Завершить раунд</button><button type="button" :disabled="busy" class="min-h-11 text-muted underline" @click="confirmRoundEnd = false">Отмена</button>
        </div>
      </div>
    </template>
    <section v-if="host" class="rounded-control bg-surface p-5" aria-label="Корректировка баллов">
      <h2 class="text-xl font-semibold">Корректировка баллов</h2>
      <p v-if="adjustmentError" role="alert" class="mt-2 text-danger">{{ adjustmentError }}</p>
      <p v-if="adjustmentNotice" role="status" class="mt-2">{{ adjustmentNotice }}</p>
      <form v-if="game.status === 'RUNNING' && !confirmingAdjustment" class="mt-3 space-y-3" @submit.prevent="prepareAdjustment">
        <label class="block">Игрок <select v-model="adjustmentPlayer" required class="block min-h-11 w-full rounded-control border border-divider bg-canvas px-2"><option value="" disabled>Выберите игрока</option><option v-for="score in game.scores" :key="score.id" :value="score.id">{{ score.name }} · {{ score.id.slice(0, 8) }} · {{ score.balance }} баллов</option></select></label>
        <label class="block">Изменение баллов <input v-model.number="adjustmentAmount" type="number" min="-1000000000" max="1000000000" step="1" required class="block min-h-11 w-full rounded-control border border-divider bg-canvas px-2"></label>
        <label class="block">Причина <input v-model="adjustmentReason" maxlength="500" required class="block min-h-11 w-full rounded-control border border-divider bg-canvas px-2"></label>
        <button type="submit" :disabled="busy || disconnected || !adjustmentAmount || !adjustmentReason.trim()" class="min-h-11 rounded-control border border-danger px-4 text-danger disabled:opacity-50">Проверить изменение</button>
      </form>
      <div v-if="confirmingAdjustment && pendingAdjustment" class="mt-3 rounded-control border border-danger p-3" role="group" aria-label="Подтверждение корректировки">
        <p>Изменить баланс игрока «{{ game.scores.find(score => score.id === pendingAdjustment?.playerId)?.name }}» на {{ pendingAdjustment.amount }}? Причина: {{ pendingAdjustment.reason }}. Запись нельзя удалить; исправление вносится отдельной корректировкой.</p>
        <button type="button" :disabled="busy || disconnected" class="mr-4 min-h-11 text-danger underline" @click="sendAdjustment">Подтвердить или повторить</button>
        <button v-if="!adjustmentUncertain" type="button" :disabled="busy" class="min-h-11 text-muted underline" @click="confirmingAdjustment = false; pendingAdjustment = null">Отмена</button>
      </div>
      <details class="mt-4" @toggle="loadAdjustments"><summary class="min-h-11 cursor-pointer">Журнал корректировок</summary>
        <p v-if="!adjustments.length" class="text-muted">Корректировок пока нет.</p>
        <ul v-else class="space-y-2"><li v-for="entry in adjustments" :key="entry.id" class="break-words">{{ entry.playerName }} · {{ entry.playerId.slice(0, 8) }}: {{ entry.amount > 0 ? '+' : '' }}{{ entry.amount }} · {{ entry.reason }} · автор {{ entry.authorId }} · {{ new Date(entry.createdAt).toLocaleString('ru-RU') }}</li></ul>
      </details>
    </section>
    <section v-if="game.scores.length && (game.phase === 'RESULT' || game.status === 'FINISHED')" :key="game.roundId ?? 'final'" class="rounded-control bg-surface p-5" aria-label="Рейтинг игроков">
      <h2 class="text-xl font-semibold">Рейтинг</h2>
      <ol class="mt-3 space-y-2"><li v-for="score in game.scores" :key="score.id" class="flex justify-between gap-3 break-words"><span>{{ game.scores.findIndex(item => item.balance === score.balance) + 1 }}. {{ score.name }}<span v-if="game.scores.filter(item => item.name === score.name).length > 1" class="text-muted"> · {{ score.id.slice(0, 8) }}</span></span><span class="shrink-0"><span v-if="game.phase === 'RESULT' && typeof score.change === 'number'" class="score-change mr-2" :class="score.change < 0 ? 'text-danger' : 'text-link'" :aria-label="`Изменение баллов ${score.change}`">{{ score.change > 0 ? '+' : score.change === 0 ? '±' : '' }}{{ score.change }}</span><AnimatedBalance v-if="game.phase === 'RESULT' && game.roundId && typeof score.change === 'number'" :balance="score.balance" :change="score.change" :round-id="game.roundId" /><template v-else>{{ score.balance }} баллов</template></span></li></ol>
    </section>
  </section>
</template>

<style scoped>
/* A confirmed change appears once when the result panel enters the page. */
.draw-result { animation: score-appear 450ms ease-out both; }
.score-change { display: inline-block; animation: score-appear 450ms ease-out 500ms both; }
@keyframes score-appear { from { opacity: 0; transform: translateY(0.35rem); } to { opacity: 1; transform: translateY(0); } }
.draw-die { display: inline-block; font-size: 3rem; line-height: 1; animation: die-turn 600ms ease-out both; }
@keyframes die-turn { from { transform: rotate(-120deg) scale(0.7); opacity: 0; } to { transform: rotate(0) scale(1); opacity: 1; } }
@media (prefers-reduced-motion: reduce) { .draw-result, .draw-die, .score-change { animation: none; } }
</style>
