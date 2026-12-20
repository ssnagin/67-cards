<script setup lang="ts">
import BlocksView from '~/components/content/BlocksView.vue'
import MediaImage from '~/components/content/MediaImage.vue'
import JeopardyPanel from '~/components/lobby/JeopardyPanel.vue'
import AuctionPanel from '~/components/lobby/AuctionPanel.vue'
import RoulettePanel from '~/components/lobby/RoulettePanel.vue'
import CasePanel from '~/components/lobby/CasePanel.vue'
import AnimatedBalance from '~/components/lobby/AnimatedBalance.vue'
import MarketScale from '~/components/lobby/MarketScale.vue'
import AppIcon from '~/components/base/AppIcon.vue'
import PlayerAvatar from '~/components/ui/PlayerAvatar.vue'
import NumberInput from '~/components/ui/NumberInput.vue'
import StatusBadge from '~/components/ui/StatusBadge.vue'
import { useApi } from '~/composables/api/useApi'
import { apiEndpoints, type GameView, type ScoreAdjustment } from '~/utils/apiEndpoints'
import type { ContentBlock } from '~/types/content/card'

const props = defineProps<{ sessionId: string; game: GameView; host?: boolean; token?: string; disconnected?: boolean }>()
const emit = defineEmits<{ updated: [game: GameView] }>()
const api = useApi()
const busy = ref(false)
const error = ref('')
const stageCaption = computed(() => {
  const label = props.game.type === 'QUIZ' ? 'Викторина' : 'Рынок прогнозов'
  const title = props.game.stageTitle?.trim()
  if (!title || label.toLowerCase() === title.toLowerCase()) {
    return label
  }
  return `${title} · ${label}`
})
const betA = ref(0)
const betB = ref(0)
const confirmation = ref<number | null>(null)
const confirmPreset = ref(false)
const confirmSkipVideo = ref(false)
const selectedAnswers = ref<number[]>([])
const pendingAnswer = ref<number | null>(null)
function toggleAnswer(position: number, checked: boolean) { selectedAnswers.value = checked ? [...selectedAnswers.value, position] : selectedAnswers.value.filter(value => value !== position) }
const singleChoiceQuiz = computed(() => !props.host && props.game.type === 'QUIZ' && props.game.answerRule !== 'ALL' && (props.game.phase === 'OPEN' || props.game.phase === 'PREPARING'))
const singleChoiceDisabled = computed(() => busy.value || !!props.disconnected || !accepting.value || props.game.chosenOption !== null)
async function answerSingle(position: number) {
  if (singleChoiceDisabled.value) return
  pendingAnswer.value = position
  try { await action('answer', position) } finally { pendingAnswer.value = null }
}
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
// Рулетка: рейтинг и бросок лидера обновляем только когда колесо остановилось (событие от RoulettePanel).
const rouletteRevealed = ref(false)
const caseRevealed = ref(false)
const revealPending = computed(() => props.game.phase === 'RESULT' && ((props.game.type === 'ROULETTE' && !rouletteRevealed.value) || (props.game.type === 'CASE' && !caseRevealed.value)))
type ScoreRow = { id: string; name: string; avatar?: string | null; balance: number; change: number }
function scoreBalance(score: Pick<ScoreRow, 'balance' | 'change'>) { return revealPending.value ? score.balance - score.change : score.balance }
const visibleScores = computed<ScoreRow[]>(() => revealPending.value ? [...props.game.scores].sort((a, b) => scoreBalance(b) - scoreBalance(a)) : props.game.scores)
function scoreRank(score: ScoreRow) { const value = scoreBalance(score); return visibleScores.value.findIndex(item => scoreBalance(item) === value) + 1 }
// Максимальная ставка рынка — доступный баланс с учётом уже сделанной ставки по этому исходу.
function marketMaxBet(position: number) {
  const free = props.game.availableBalance ?? 0
  return Math.max(0, free + (position === 0 ? props.game.betA : props.game.betB))
}
watch(() => props.game.serverNow, value => { clockOffset.value = Date.parse(value) - Date.now() }, { immediate: true })
const blocks = computed(() => Array.isArray(props.game.question) ? props.game.question as ContentBlock[] : [])
watch(() => props.game.roundId, () => { selectedAnswers.value = []; pendingAnswer.value = null; generation++; error.value = ''; confirmation.value = null; confirmPreset.value = false; confirmSkipVideo.value = false; confirmRoundEnd.value = false; rouletteRevealed.value = false; caseRevealed.value = false; betA.value = props.game.betA; betB.value = props.game.betB }, { immediate: true })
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
async function action(kind: 'answer' | 'bet' | 'next' | 'close' | 'resolve' | 'reveal-preset' | 'start-video' | 'skip-video', option = 0, amount = 0) {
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
    else if (kind === 'reveal-preset') result = await api.request(apiEndpoints.sessions.revealPreset(props.sessionId), { body: { roundId } })
    else if (kind === 'start-video') result = await api.request(apiEndpoints.sessions.startMarketVideo(props.sessionId), { body: { roundId } })
    else if (kind === 'skip-video') result = await api.request(apiEndpoints.sessions.skipMarketVideo(props.sessionId), { body: { roundId } })
    else result = await api.request(apiEndpoints.sessions.resolve(props.sessionId), { body: { roundId, option } })
    if (current === generation) { confirmation.value = null; confirmPreset.value = false; confirmSkipVideo.value = false; confirmRoundEnd.value = false; emit('updated', result) }
  } catch (failure) {
    if (current === generation) error.value = (failure as { data?: { message?: string } }).data?.message || 'Не удалось подтвердить действие. Проверьте соединение и повторите.'
  } finally { busy.value = false }
}
</script>

<template>
  <section class="my-6 w-full space-y-4 max-sm:text-center" aria-label="Игровая сессия">
    <div v-if="disconnected" class="rounded-control border-2 border-orange-300 bg-orange-50 px-4 py-3 text-sm font-semibold text-orange-800" role="status">
      <span aria-hidden="true">! </span>Связь потеряна. Данные могут устареть; действия временно недоступны.
    </div>
    <div v-if="error" class="rounded-control border-2 border-danger/40 bg-red-50 px-4 py-3 text-sm font-semibold text-danger" role="alert">
      <span aria-hidden="true">✕ </span>{{ error }}
    </div>

    <!-- Бросок кубика для лидера -->
    <section v-if="game.leaderDraw && !revealPending" :key="game.roundId ?? 'draw'" class="draw-result rounded-card border-2 border-navy-600 bg-peach-100 p-5 text-center shadow-retro" aria-label="Результат броска кубика" role="status">
      <h2 class="heading-display text-xl">Бросок для лидера</h2>
      <span class="draw-die my-2 inline-grid h-16 w-16 place-items-center rounded-2xl border-2 border-navy-600 bg-surface font-display text-4xl text-navy-700" aria-hidden="true">{{ ['⚀', '⚁', '⚂', '⚃', '⚄', '⚅'][game.leaderDraw.face - 1] }}</span>
      <div class="mt-1 flex flex-wrap items-center justify-center gap-2.5">
        <PlayerAvatar :avatar="game.leaderDraw.playerAvatar" :name="game.leaderDraw.playerName" size="lg" highlight />
        <p class="break-words font-bold">{{ game.leaderDraw.playerName }} · выпало {{ game.leaderDraw.face }} из {{ game.leaderDraw.sides }}</p>
      </div>
      <p class="mt-1 text-sm">{{ game.leaderDraw.applied ? `Баланс уменьшен: ${game.leaderDraw.balanceBefore} → ${game.leaderDraw.balanceAfter}` : `Баланс не изменился: ${game.leaderDraw.balanceAfter}` }}</p>
    </section>

    <CasePanel v-if="game.type === 'CASE' && game.roundId && game.status !== 'FINISHED'" :session-id="sessionId" :host="host" :token="token" :disconnected="disconnected" @revealed="caseRevealed = $event" />
    <RoulettePanel v-else-if="game.type === 'ROULETTE' && game.roundId && game.status !== 'FINISHED'" :session-id="sessionId" :host="host" :token="token" :disconnected="disconnected" @revealed="rouletteRevealed = $event" />
    <AuctionPanel v-else-if="game.type === 'AUCTION' && game.roundId && game.status !== 'FINISHED'" :session-id="sessionId" :host="host" :token="token" :disconnected="disconnected" />
    <JeopardyPanel v-else-if="game.type === 'JEOPARDY' && game.status !== 'FINISHED'" :session-id="sessionId" :game="game" :host="host" :token="token" :disconnected="disconnected" @updated="emit('updated', $event)" />

    <template v-if="game.status === 'FINISHED'">
      <div class="retro-panel text-center">
        <span class="mx-auto grid h-14 w-14 place-items-center rounded-2xl border-2 border-orange-300 bg-orange-50 text-orange-700" aria-hidden="true"><AppIcon name="ranking" :size="24" /></span>
        <h2 class="heading-display mt-3 text-2xl">Игра завершена</h2>
        <div v-if="game.scores.length" class="mt-3 flex flex-wrap items-center justify-center gap-2">
          <template v-for="winner in game.scores.filter(item => item.balance === game.scores[0]?.balance)" :key="winner.id">
            <PlayerAvatar :avatar="winner.avatar" :name="winner.name" size="lg" highlight />
          </template>
        </div>
        <p v-if="game.scores.length" class="mt-2 break-words text-lg font-bold text-sage-800">Победители: {{ game.scores.filter(item => item.balance === game.scores[0]?.balance).map(item => item.name).join(', ') }}</p>
      </div>
    </template>

    <button v-else-if="(game.type === 'AUCTION' || game.type === 'ROULETTE' || game.type === 'CASE') && game.roundId && game.phase === 'RESULT' && host && !revealPending" type="button" class="btn-primary" :disabled="busy || disconnected" @click="action('next')">Далее</button>

    <template v-else-if="game.type !== 'JEOPARDY' && game.type !== 'AUCTION' && game.type !== 'ROULETTE' && game.type !== 'CASE' && game.roundId && game.phase === 'RESULT'">
      <section class="retro-panel" aria-label="Результат раунда" role="status">
        <div class="flex flex-wrap items-center justify-between gap-2 max-sm:justify-center">
          <p class="eyebrow">{{ game.stageTitle }} · Результат</p>
          <StatusBadge tone="sage">Раунд завершён</StatusBadge>
        </div>
        <h2 class="heading-display mt-3 text-xl">{{ game.type === 'QUIZ' ? 'Ответ раскрыт' : 'Исход определён' }}</h2>
        <MarketScale v-if="game.type === 'MARKET' && game.marketStats" class="mt-3" :stats="game.marketStats" :options="game.options" />
        <p class="mt-3 break-words rounded-control border-2 border-sage-400 bg-sage-50 px-4 py-3 font-semibold text-sage-900">✓ Правильный {{ game.type === 'QUIZ' ? 'ответ' : 'исход' }} — {{ game.options.filter(option => game.correctOptions?.includes(option.position) || option.position === game.correctOption).map(option => option.text).join(', ') }}</p>
        <p v-if="!host && game.type === 'QUIZ'" class="mt-3 font-semibold">{{ game.chosenOption === null ? 'Вы не ответили' : (game.answerRule === 'ALL' ? JSON.stringify(game.chosenOptions?.slice().sort()) === JSON.stringify(game.correctOptions?.slice().sort()) : game.correctOptions?.includes(game.chosenOption)) ? '✓ Вы ответили верно' : '✕ Вы ответили неверно' }}</p>
        <MediaImage v-if="game.image" class="mt-3" :path="host ? `/api/sessions/${sessionId}/game/images/${game.image.id}` : `/api/lobby/${sessionId}/game/images/${game.image.id}`" :player-token="host ? undefined : token" :alt="game.type === 'QUIZ' ? 'Изображение ответа' : 'Изображение события'" />
        <button v-if="host" type="button" class="btn-primary mt-4" :disabled="busy || disconnected" @click="action('next')">Далее</button>
      </section>
    </template>

    <template v-else-if="game.type !== 'JEOPARDY' && game.type !== 'AUCTION' && game.type !== 'ROULETTE' && game.type !== 'CASE' && game.roundId">
      <div class="retro-panel">
        <div class="flex flex-wrap items-center justify-between gap-2 max-sm:justify-center">
          <p class="eyebrow">{{ stageCaption }}</p>
          <StatusBadge :tone="game.phase === 'PREPARING' ? 'navy' : game.phase === 'OPEN' ? 'teal' : 'orange'">{{ game.phase === 'PREPARING' ? 'Отсчёт' : game.phase === 'OPEN' ? 'Идёт раунд' : game.phase === 'AWAIT_RESULT' ? 'Ожидание ведущего' : 'Результат' }}</StatusBadge>
        </div>
        <BlocksView v-if="game.phase !== 'PREPARING' && game.type === 'QUIZ'" :blocks="blocks" emphasis class="mt-3" />
        <h2 v-else-if="game.phase !== 'PREPARING'" class="mt-3 break-words text-xl font-bold">{{ game.question }}</h2>
        <MediaImage v-if="game.image && game.phase !== 'PREPARING'" class="mt-3" :path="host ? `/api/sessions/${sessionId}/game/images/${game.image.id}` : `/api/lobby/${sessionId}/game/images/${game.image.id}`" :player-token="host ? undefined : token" :alt="game.type === 'QUIZ' ? 'Изображение ответа' : 'Изображение события'" />

        <p v-if="game.phase === 'PREPARING' && countdown > 0" class="mt-3 inline-flex rounded-full border-2 border-navy-600 bg-navy-600 px-4 py-1.5 text-sm font-bold text-peach-100" role="status">Приготовьтесь: начало через {{ countdown }} сек.</p>
        <p v-else-if="accepting" class="mt-3 inline-flex rounded-full border-2 border-terracotta-600 bg-brand-primary px-4 py-1.5 text-sm font-bold text-white" role="timer">До закрытия: примерно {{ seconds }} сек.</p>
        <p v-else-if="game.phase === 'AWAIT_RESULT'" class="mt-3 text-sm font-semibold text-orange-800" role="status">{{ game.marketVideoStarted ? 'Ставки закрыты. Видео показывается на экране презентации.' : 'Ставки закрыты. Ожидаем решение ведущего.' }}</p>

        <div v-if="game.type === 'MARKET'" class="mt-3 flex flex-wrap gap-2 text-sm">
          <span v-if="!host && game.availableBalance !== null" class="badge badge-sage">Доступно: {{ game.availableBalance }} баллов</span>
        </div>
        <MarketScale v-if="game.type === 'MARKET' && game.marketStats" class="mt-3" :stats="game.marketStats" :options="game.options" />

        <ul class="mt-4 space-y-2">
          <li v-for="option in game.options" :key="option.position" class="overflow-hidden rounded-control border-2" :class="game.type === 'QUIZ' && game.phase === 'RESULT' && (game.correctOptions?.includes(option.position) || game.correctOption === option.position) ? 'border-sage-400 bg-sage-50' : 'border-divider bg-raised'">
            <component
              :is="singleChoiceQuiz ? 'button' : 'div'"
              :type="singleChoiceQuiz ? 'button' : undefined"
              :disabled="singleChoiceQuiz ? singleChoiceDisabled : undefined"
              class="block w-full p-3 text-left"
              :class="singleChoiceQuiz ? 'transition-colors hover:bg-peach-100 focus-visible:outline focus-visible:outline-2 focus-visible:-outline-offset-2 focus-visible:outline-focus disabled:cursor-not-allowed disabled:opacity-60 disabled:hover:bg-transparent' : ''"
              @click="singleChoiceQuiz && answerSingle(option.position)"
            >
              <div class="flex flex-wrap items-center justify-between gap-2">
                <span class="min-w-0 break-words font-semibold">
                  {{ option.text }}
                  <span v-if="game.phase === 'RESULT' && (game.correctOptions?.includes(option.position) || game.correctOption === option.position)" class="ml-1 font-bold text-sage-700">✓ Верный исход</span>
                  <span v-else-if="game.phase === 'RESULT' && game.chosenOption === option.position" class="ml-1 font-bold text-danger">✕ Ваш ответ</span>
                </span>
                <span v-if="pendingAnswer === option.position" class="badge badge-navy" role="status">Отправляем…</span>
                <span v-else-if="game.chosenOption === option.position && game.type === 'QUIZ' && !host" class="badge badge-sage">Ответ принят ✓</span>
                <UCheckbox v-if="!host && game.type === 'QUIZ' && game.answerRule === 'ALL' && (game.phase === 'OPEN' || game.phase === 'PREPARING')" :model-value="selectedAnswers.includes(option.position)" :disabled="busy || disconnected || !accepting || game.chosenOption !== null" :aria-label="`Выбрать ${option.text}`" @update:model-value="toggleAnswer(option.position, $event)" />
                <button v-if="host && game.type === 'MARKET' && game.phase === 'AWAIT_RESULT' && !game.presetOutcomeEnabled" type="button" class="btn-secondary !min-h-10 !px-3 !py-1.5" :disabled="busy || disconnected" @click="confirmation = option.position">Выбрать исход</button>
              </div>
              <form v-if="!host && game.type === 'MARKET' && (game.phase === 'OPEN' || game.phase === 'PREPARING')" class="mt-3 flex flex-wrap items-end gap-2" @submit.prevent="action('bet', option.position, option.position === 0 ? betA : betB)">
                <label class="flex items-center gap-2 text-sm font-semibold">Ставка
                  <NumberInput v-if="option.position === 0" v-model.number="betA" class="!w-28" :min="0" :max="marketMaxBet(0)" required :disabled="busy || disconnected || (!game.allowChange && game.betA > 0)" />
                  <NumberInput v-else v-model.number="betB" class="!w-28" :min="0" :max="marketMaxBet(1)" required :disabled="busy || disconnected || (!game.allowChange && game.betB > 0)" />
                </label>
                <button type="submit" :disabled="busy || disconnected || !accepting || (!game.allowChange && (option.position === 0 ? game.betA > 0 : game.betB > 0))" class="btn-primary !min-h-10 !px-3 !py-1.5">Поставить</button>
                <span class="text-xs text-muted">Принято: {{ option.position === 0 ? game.betA : game.betB }} · минимум {{ game.minBet }} · максимум {{ marketMaxBet(option.position) }}</span>
              </form>
            </component>
          </li>
        </ul>
        <div v-if="host && game.type === 'MARKET' && game.phase === 'AWAIT_RESULT' && game.presetOutcomeEnabled && !game.marketVideoAvailable" class="mt-4">
          <button v-if="!confirmPreset" type="button" class="btn-primary" :disabled="busy || disconnected" @click="confirmPreset = true">Раскрыть заданный исход</button>
          <div v-else class="rounded-control border-2 border-divider bg-surface p-4" role="group" aria-label="Подтвердить раскрытие результата">
            <p class="text-sm font-semibold">Раскрыть заданный исход и начислить баллы? Результат нельзя изменить.</p>
            <div class="mt-3 flex flex-wrap gap-2"><button type="button" class="btn-primary" :disabled="busy || disconnected" @click="action('reveal-preset')">Подтвердить</button><button type="button" class="btn-ghost" :disabled="busy" @click="confirmPreset = false">Отмена</button></div>
          </div>
        </div>
        <div v-if="host && game.type === 'MARKET' && game.phase === 'AWAIT_RESULT' && game.marketVideoAvailable" class="mt-4 space-y-3">
          <button v-if="!game.marketVideoStarted" type="button" class="btn-primary" :disabled="busy || disconnected" @click="action('start-video')">Показать видео на презентации</button>
          <p v-else class="text-sm font-semibold" role="status">Видео запущено. После его окончания исход раскроется автоматически.</p>
          <button v-if="!confirmSkipVideo" type="button" class="btn-ghost" :disabled="busy || disconnected" @click="confirmSkipVideo = true">Раскрыть исход без видео</button>
          <div v-else class="rounded-control border-2 border-divider bg-surface p-4" role="group" aria-label="Подтвердить раскрытие без видео">
            <p class="text-sm font-semibold">Пропустить видео и раскрыть исход? Баллы будут начислены, отменить это нельзя.</p>
            <div class="mt-3 flex flex-wrap gap-2"><button type="button" class="btn-danger" :disabled="busy || disconnected" @click="action('skip-video')">Пропустить и раскрыть</button><button type="button" class="btn-ghost" :disabled="busy" @click="confirmSkipVideo = false">Отмена</button></div>
          </div>
        </div>

        <button v-if="!host && game.type === 'QUIZ' && game.answerRule === 'ALL' && (game.phase === 'OPEN' || game.phase === 'PREPARING')" type="button" class="btn-primary mt-4" :disabled="busy || disconnected || !accepting || !selectedAnswers.length || game.chosenOption !== null" @click="action('answer')">{{ busy ? 'Отправляем…' : 'Ответить' }}</button>

        <div v-if="confirmation !== null" class="mt-4 rounded-control border-2 border-divider bg-surface p-4" role="group" aria-label="Подтвердить результат рынка">
          <p class="text-sm font-semibold">Зафиксировать исход «{{ game.options.find(item => item.position === confirmation)?.text }}»? Расчёт изменить нельзя.</p>
          <div class="mt-3 flex flex-wrap gap-2">
            <button type="button" class="btn-primary !min-h-10 !px-3 !py-1.5" :disabled="busy || disconnected" @click="action('resolve', confirmation)">{{ busy ? 'Сохраняем…' : 'Подтвердить' }}</button>
            <button type="button" class="btn-ghost" :disabled="busy" @click="confirmation = null">Отмена</button>
          </div>
        </div>

        <div v-if="host" class="mt-4 flex flex-wrap gap-2 max-sm:justify-center">
          <button v-if="game.phase === 'OPEN' && !confirmRoundEnd" type="button" class="btn-danger" :disabled="busy || disconnected" @click="confirmRoundEnd = true">{{ game.type === 'MARKET' ? 'Закрыть приём ставок' : 'Завершить вопрос' }}</button>
          <button v-if="game.phase === 'RESULT'" type="button" class="btn-primary" :disabled="busy || disconnected" @click="action('next')">Далее</button>
        </div>
        <div v-if="host && game.phase === 'OPEN' && confirmRoundEnd" class="mt-3 rounded-control border-2 border-danger/40 bg-red-50 p-4" role="group" aria-label="Подтвердить завершение раунда">
          <p class="text-sm font-semibold">Завершить раунд сейчас? После этого игроки не смогут изменить или отправить действие.</p>
          <div class="mt-3 flex flex-wrap gap-2">
            <button type="button" :disabled="busy || disconnected" class="btn-danger-solid" @click="action('close')">{{ busy ? 'Завершаем…' : 'Завершить раунд' }}</button>
            <button type="button" :disabled="busy" class="btn-ghost" @click="confirmRoundEnd = false">Отмена</button>
          </div>
        </div>
      </div>
    </template>

    <!-- Корректировка баллов (только ведущий) -->
    <section v-if="host" class="retro-panel" aria-label="Корректировка баллов">
      <details>
        <summary class="flex min-h-11 cursor-pointer flex-wrap items-center justify-between gap-2 text-lg font-bold">
          <span class="heading-display text-lg">Корректировка баллов</span>
        </summary>
        <p v-if="adjustmentError" role="alert" class="mt-2 rounded-control border-2 border-danger/40 bg-red-50 px-3 py-2 text-sm font-semibold text-danger">{{ adjustmentError }}</p>
        <p v-if="adjustmentNotice" role="status" class="mt-2 rounded-control border-2 border-sage-400 bg-sage-50 px-3 py-2 text-sm font-semibold text-sage-800">{{ adjustmentNotice }}</p>
        <form v-if="game.status === 'RUNNING' && !confirmingAdjustment" class="mt-3 space-y-3" @submit.prevent="prepareAdjustment">
          <label class="block text-sm font-semibold">Игрок
            <select v-model="adjustmentPlayer" required class="retro-field mt-1">
              <option value="" disabled>Выберите игрока</option>
              <option v-for="score in game.scores" :key="score.id" :value="score.id">{{ score.name }} · {{ score.id.slice(0, 8) }} · {{ score.balance }} баллов</option>
            </select>
          </label>
          <div class="grid gap-3 sm:grid-cols-2">
            <label class="block text-sm font-semibold">Изменение баллов <span class="font-normal text-muted">(±)</span><NumberInput v-model.number="adjustmentAmount" class="mt-1" :min="-1000000000" :max="1000000000" step="1" required /></label>
            <label class="block text-sm font-semibold">Причина<input v-model="adjustmentReason" maxlength="500" required class="retro-field mt-1"></label>
          </div>
          <button type="submit" :disabled="busy || disconnected || !adjustmentAmount || !adjustmentReason.trim()" class="btn-secondary !border-danger/50 !text-danger">Проверить изменение</button>
        </form>
        <div v-if="confirmingAdjustment && pendingAdjustment" class="mt-3 rounded-control border-2 border-danger/40 bg-red-50 p-4" role="group" aria-label="Подтверждение корректировки">
          <p class="text-sm leading-6">Изменить баланс игрока «{{ game.scores.find(score => score.id === pendingAdjustment?.playerId)?.name }}» на <strong>{{ pendingAdjustment.amount }}</strong>? Причина: {{ pendingAdjustment.reason }}. Запись нельзя удалить; исправление вносится отдельной корректировкой.</p>
          <div class="mt-3 flex flex-wrap gap-2">
            <button type="button" :disabled="busy || disconnected" class="btn-danger-solid" @click="sendAdjustment">{{ busy ? 'Сохраняем…' : 'Подтвердить или повторить' }}</button>
            <button v-if="!adjustmentUncertain" type="button" :disabled="busy" class="btn-ghost" @click="confirmingAdjustment = false; pendingAdjustment = null">Отмена</button>
          </div>
        </div>
        <details class="mt-4" @toggle="loadAdjustments">
          <summary class="min-h-11 cursor-pointer py-2 text-sm font-semibold">Журнал корректировок</summary>
          <p v-if="!adjustments.length" class="text-sm text-muted">Корректировок пока нет.</p>
          <ul v-else class="space-y-2">
            <li v-for="entry in adjustments" :key="entry.id" class="flex items-start gap-2 break-words rounded-control border border-divider bg-surface px-3 py-2 text-sm">
              <PlayerAvatar :avatar="entry.playerAvatar" :name="entry.playerName" size="sm" />
              <span class="min-w-0">{{ entry.playerName }} · {{ entry.playerId.slice(0, 8) }}: <strong class="tabular-nums">{{ entry.amount > 0 ? '+' : '' }}{{ entry.amount }}</strong> · {{ entry.reason }} · автор {{ entry.authorId }} · {{ new Date(entry.createdAt).toLocaleString('ru-RU') }}</span>
            </li>
          </ul>
        </details>
      </details>
    </section>

    <!-- Рейтинг -->
    <section v-if="visibleScores.length && (game.phase === 'RESULT' || game.status === 'FINISHED')" :key="game.roundId ?? 'final'" class="retro-panel" aria-label="Рейтинг игроков">
      <h2 class="heading-display text-xl">Рейтинг</h2>
      <p v-if="revealPending" class="mt-1 text-sm text-muted" role="status">Итоги и изменения баллов появятся после остановки рулетки.</p>
      <ol class="mt-3 space-y-2">
        <li v-for="score in visibleScores" :key="score.id" class="flex items-center justify-between gap-3 rounded-control border-2 border-divider bg-surface px-3 py-2 break-words">
          <span class="flex min-w-0 items-center gap-2.5">
            <PlayerAvatar :avatar="score.avatar" :name="score.name" size="md" :highlight="scoreRank(score) === 1" />
            <span class="grid h-7 w-7 shrink-0 place-items-center rounded-full font-display text-xs" :class="scoreRank(score) === 1 ? 'bg-brand-primary text-white' : 'bg-raised text-navy-700'" aria-hidden="true">{{ scoreRank(score) }}</span>
            <span class="min-w-0 break-words font-semibold">{{ score.name }}<span v-if="visibleScores.filter(item => item.name === score.name).length > 1" class="text-muted"> · {{ score.id.slice(0, 8) }}</span></span>
          </span>
          <span class="shrink-0 tabular-nums">
            <template v-if="revealPending">{{ scoreBalance(score) }} баллов</template>
            <template v-else>
              <span v-if="game.phase === 'RESULT' && typeof score.change === 'number'" class="score-change mr-2 font-bold" :class="score.change < 0 ? 'text-danger' : score.change > 0 ? 'text-sage-700' : 'text-muted'" :aria-label="`Изменение баллов ${score.change}`">{{ score.change > 0 ? '+' : score.change === 0 ? '±' : '' }}{{ score.change }}</span>
              <AnimatedBalance v-if="game.phase === 'RESULT' && game.roundId && typeof score.change === 'number'" :balance="score.balance" :change="score.change" :round-id="game.roundId" /><template v-else>{{ score.balance }} баллов</template>
            </template>
          </span>
        </li>
      </ol>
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
