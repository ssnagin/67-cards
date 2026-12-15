<script setup lang="ts">
import BlocksView from '~/components/content/BlocksView.vue'
import MediaImage from '~/components/content/MediaImage.vue'
import AnimatedBalance from '~/components/lobby/AnimatedBalance.vue'
import { useApi } from '~/composables/api/useApi'
import { apiEndpoints, type GameView } from '~/utils/apiEndpoints'
import type { ContentBlock } from '~/types/content/card'

const props = defineProps<{ sessionId: string; game: GameView; host?: boolean; token?: string; disconnected?: boolean }>()
const emit = defineEmits<{ updated: [game: GameView] }>()
const api = useApi()
const busy = ref(false)
const error = ref('')
const betA = ref(0)
const betB = ref(0)
const confirmation = ref<number | null>(null)
const confirmRoundEnd = ref(false)
const now = ref(Date.now())
const clockOffset = ref(0)
let clock: ReturnType<typeof setInterval> | undefined
let openTimer: ReturnType<typeof setTimeout> | undefined
let fetchingOpen = false
let generation = 0
const seconds = computed(() => props.game.deadline ? Math.max(0, Math.ceil((Date.parse(props.game.deadline) - now.value - clockOffset.value) / 1000)) : 0)
const countdown = computed(() => props.game.opensAt ? Math.max(0, Math.ceil((Date.parse(props.game.opensAt) - now.value - clockOffset.value) / 1000)) : 0)
const accepting = computed(() => props.game.phase === 'OPEN' || (props.game.phase === 'PREPARING' && countdown.value === 0))
watch(() => props.game.serverNow, value => { clockOffset.value = Date.parse(value) - Date.now() }, { immediate: true })
const blocks = computed(() => Array.isArray(props.game.question) ? props.game.question as ContentBlock[] : [])
watch(() => props.game.roundId, () => { generation++; error.value = ''; confirmation.value = null; confirmRoundEnd.value = false; betA.value = props.game.betA; betB.value = props.game.betB }, { immediate: true })
async function fetchAtStart() {
  if (fetchingOpen || props.game.phase !== 'PREPARING' || countdown.value > 0 || props.disconnected) return
  const current = generation
  fetchingOpen = true
  try {
    const result = props.host
      ? await api.request(apiEndpoints.sessions.game(props.sessionId))
      : await api.request(apiEndpoints.lobby.game(props.sessionId), { headers: { 'X-Player-Token': props.token ?? '' } })
    if (current !== generation) return
    error.value = ''
    emit('updated', result)
    if (result.phase === 'PREPARING') openTimer = setTimeout(() => { void fetchAtStart() }, 150)
  } catch {
    if (current === generation) { error.value = 'Не удалось получить вопрос. Повторяем подключение.'; openTimer = setTimeout(() => { void fetchAtStart() }, 1000) }
  } finally { fetchingOpen = false }
}
watch([() => props.game.phase, countdown, () => props.disconnected], () => {
  if (props.game.phase === 'PREPARING' && countdown.value === 0 && !props.disconnected) void fetchAtStart()
}, { immediate: true })
// Sub-second refresh prevents a one-second round from ending before controls unlock.
onMounted(() => { clock = setInterval(() => { now.value = Date.now() }, 50) })
onBeforeUnmount(() => { generation++; clearInterval(clock); clearTimeout(openTimer) })
async function action(kind: 'answer' | 'bet' | 'next' | 'close' | 'resolve', option = 0, amount = 0) {
  const roundId = props.game.roundId
  if (!roundId || busy.value || props.disconnected) return
  const current = generation
  busy.value = true
  error.value = ''
  try {
    const headers = { 'X-Player-Token': props.token ?? '' }
    let result: GameView
    if (kind === 'answer') result = await api.request(apiEndpoints.lobby.answer(props.sessionId), { body: { roundId, option }, headers })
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
    <template v-if="game.status === 'FINISHED'">
      <h2 class="text-2xl font-semibold">Игра завершена</h2>
      <p v-if="game.scores.length">Победители: {{ game.scores.filter(item => item.balance === game.scores[0]?.balance).map(item => item.name).join(', ') }}</p>
      <p>Итоговый рейтинг</p>
    </template>
    <template v-else-if="game.roundId && game.phase === 'RESULT'">
      <section class="rounded-control bg-surface p-5" aria-label="Результат раунда" role="status">
        <p class="text-sm text-muted">{{ game.stageTitle }} · Результат</p>
        <h2 class="mt-3 text-xl font-semibold">{{ game.type === 'QUIZ' ? 'Ответ раскрыт' : 'Исход определён' }}</h2>
        <p class="mt-2 break-words">✓ Правильный {{ game.type === 'QUIZ' ? 'ответ' : 'исход' }} — {{ game.options.find(option => option.position === game.correctOption)?.text }}</p>
        <p v-if="!host && game.type === 'QUIZ'" class="mt-2">{{ game.chosenOption === null ? 'Вы не ответили' : game.chosenOption === game.correctOption ? '✓ Вы ответили верно' : '✕ Вы ответили неверно' }}</p>
        <MediaImage v-if="game.image" :path="host ? `/api/sessions/${sessionId}/game/images/${game.image.id}` : `/api/lobby/${sessionId}/game/images/${game.image.id}`" :player-token="host ? undefined : token" :alt="game.type === 'QUIZ' ? 'Изображение ответа' : 'Изображение события'" />
        <button v-if="host" type="button" class="mt-4 min-h-11 rounded-control bg-brand-primary px-4 font-semibold disabled:opacity-50" :disabled="busy || disconnected" @click="action('next')">Далее</button>
      </section>
    </template>
    <template v-else-if="game.roundId">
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
              <span class="min-w-0 break-words">{{ option.text }} <span v-if="game.phase === 'RESULT' && game.correctOption === option.position" class="text-link">✓ Верный исход</span><span v-else-if="game.phase === 'RESULT' && game.chosenOption === option.position" class="text-danger">✕ Ваш ответ</span></span>
              <button v-if="!host && game.type === 'QUIZ' && (game.phase === 'OPEN' || game.phase === 'PREPARING')" type="button" class="min-h-11 rounded-control bg-brand-primary px-4 font-semibold disabled:opacity-50" :disabled="busy || disconnected || !accepting || game.chosenOption !== null" @click="action('answer', option.position)">{{ game.chosenOption === option.position ? 'Ответ принят' : 'Ответить' }}</button>
              <button v-if="host && game.type === 'MARKET' && game.phase === 'AWAIT_RESULT'" type="button" class="min-h-11 text-link underline disabled:opacity-50" :disabled="busy || disconnected" @click="confirmation = option.position">Выбрать исход</button>
            </div>
            <form v-if="!host && game.type === 'MARKET' && (game.phase === 'OPEN' || game.phase === 'PREPARING')" class="mt-3 flex flex-wrap items-end gap-2" @submit.prevent="action('bet', option.position, option.position === 0 ? betA : betB)">
              <label class="text-sm">Ставка<input v-if="option.position === 0" v-model.number="betA" type="number" min="0" :max="game.maxBet" required :disabled="busy || disconnected || (!game.allowChange && game.betA > 0)" class="ml-2 min-h-11 w-28 rounded-control border border-divider bg-canvas px-2"><input v-else v-model.number="betB" type="number" min="0" :max="game.maxBet" required :disabled="busy || disconnected || (!game.allowChange && game.betB > 0)" class="ml-2 min-h-11 w-28 rounded-control border border-divider bg-canvas px-2"></label>
              <button type="submit" :disabled="busy || disconnected || !accepting || (!game.allowChange && (option.position === 0 ? game.betA > 0 : game.betB > 0))" class="min-h-11 rounded-control bg-brand-primary px-3 disabled:opacity-50">Поставить</button>
              <span class="text-sm text-muted">Принято: {{ option.position === 0 ? game.betA : game.betB }} · от {{ game.minBet }} до {{ game.maxBet }}</span>
            </form>
          </li>
        </ul>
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
    <section v-if="game.scores.length && (game.phase === 'RESULT' || game.status === 'FINISHED')" :key="game.roundId ?? 'final'" class="rounded-control bg-surface p-5" aria-label="Рейтинг игроков">
      <h2 class="text-xl font-semibold">Рейтинг</h2>
      <ol class="mt-3 space-y-2"><li v-for="score in game.scores" :key="score.id" class="flex justify-between gap-3 break-words"><span>{{ game.scores.findIndex(item => item.balance === score.balance) + 1 }}. {{ score.name }}<span v-if="game.scores.filter(item => item.name === score.name).length > 1" class="text-muted"> · {{ score.id.slice(0, 8) }}</span></span><span class="shrink-0"><span v-if="game.phase === 'RESULT' && typeof score.change === 'number'" class="score-change mr-2" :class="score.change < 0 ? 'text-danger' : 'text-link'" :aria-label="`Изменение баллов ${score.change}`">{{ score.change > 0 ? '+' : score.change === 0 ? '±' : '' }}{{ score.change }}</span><AnimatedBalance v-if="game.phase === 'RESULT' && game.roundId && typeof score.change === 'number'" :balance="score.balance" :change="score.change" :round-id="game.roundId" /><template v-else>{{ score.balance }} баллов</template></span></li></ol>
    </section>
  </section>
</template>

<style scoped>
/* A confirmed change appears once when the result panel enters the page. */
.score-change { display: inline-block; animation: score-appear 450ms ease-out 500ms both; }
@keyframes score-appear { from { opacity: 0; transform: translateY(0.35rem); } to { opacity: 1; transform: translateY(0); } }
@media (prefers-reduced-motion: reduce) { .score-change { animation: none; } }
</style>
