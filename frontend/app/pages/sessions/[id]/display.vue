<script setup lang="ts">
import BlocksView from '~/components/content/BlocksView.vue'
import MediaImage from '~/components/content/MediaImage.vue'
import RouletteWheel from '~/components/lobby/RouletteWheel.vue'
import CaseBox from '~/components/lobby/CaseBox.vue'
import { useApi } from '~/composables/api/useApi'
import { apiEndpoints, type HostLobbySession, type GameView, type JeopardyView, type AuctionView, type RouletteView, type CaseView } from '~/utils/apiEndpoints'
import { boardRows, boardQuestion } from '~/utils/content/jeopardy-board.mjs'
import type { ContentBlock } from '~/types/content/card'
import auth from '~/middleware/auth/auth'

definePageMeta({ middleware: auth, layout: false })
useHead({ title: '67 Cards — Презентация игры' })
const route = useRoute()
const api = useApi()
const session = ref<HostLobbySession>()
const game = ref<GameView>()
const board = ref<JeopardyView>()
const auction = ref<AuctionView>()
const roulette = ref<RouletteView>()
const caseState = ref<CaseView>()
const error = ref('')
const now = ref(Date.now())
const offset = ref(0)
let timer: ReturnType<typeof setTimeout> | undefined
let clock: ReturnType<typeof setInterval> | undefined
let stopped = false
const seconds = computed(() => game.value?.deadline ? Math.max(0, Math.ceil((Date.parse(game.value.deadline) - now.value - offset.value) / 1000)) : null)
const readySeconds = computed(() => game.value?.opensAt ? Math.max(0, Math.ceil((Date.parse(game.value.opensAt) - now.value - offset.value) / 1000)) : null)
const matchingBoard = computed(() => board.value?.roundId === game.value?.roundId && board.value?.phase === game.value?.phase ? board.value : undefined)
const matchingAuction = computed(() => auction.value?.roundId === game.value?.roundId && auction.value?.phase === game.value?.phase ? auction.value : undefined)
const matchingRoulette = computed(() => roulette.value?.roundId === game.value?.roundId && roulette.value?.phase === game.value?.phase ? roulette.value : undefined)
const matchingCase = computed(() => caseState.value?.roundId === game.value?.roundId && caseState.value?.phase === game.value?.phase ? caseState.value : undefined)
const caseRevealed = ref(false)
let caseRevealTimer: ReturnType<typeof setTimeout> | undefined
watch(() => matchingCase.value?.phase === 'RESULT' ? matchingCase.value.roundId : null, roundId => {
  clearTimeout(caseRevealTimer)
  caseRevealed.value = false
  if (!roundId) return
  if (window.matchMedia('(prefers-reduced-motion: reduce)').matches) caseRevealed.value = true
  else caseRevealTimer = setTimeout(() => { caseRevealed.value = true }, 2400)
})
const caseTone = computed<'positive' | 'negative' | 'neutral'>(() => {
  const changes = matchingCase.value?.results.map(result => result.change) ?? []
  if (changes.length && changes.every(change => change > 0)) return 'positive'
  if (changes.length && changes.every(change => change < 0)) return 'negative'
  return 'neutral'
})
function signedCase(value: number) { return `${value > 0 ? '+' : value === 0 ? '±' : ''}${value}` }
const rouletteRevealed = ref(false)
let rouletteRevealTimer: ReturnType<typeof setTimeout> | undefined
watch(() => matchingRoulette.value?.result, result => {
  clearTimeout(rouletteRevealTimer)
  rouletteRevealed.value = false
  if (result === null || result === undefined) return
  if (window.matchMedia('(prefers-reduced-motion: reduce)').matches) rouletteRevealed.value = true
  else rouletteRevealTimer = setTimeout(() => { rouletteRevealed.value = true }, 5800)
})
const red = new Set([1,3,5,7,9,12,14,16,18,19,21,23,25,27,30,32,34,36])
const rouletteResult = computed(() => matchingRoulette.value?.result == null ? '' : `${matchingRoulette.value.result} · ${matchingRoulette.value.result === 0 ? 'зеро' : red.has(matchingRoulette.value.result) ? 'красное' : 'чёрное'}`)
async function refresh() {
  try {
    const id = String(route.params.id)
    const nextSession = await api.request(apiEndpoints.sessions.get(id))
    const nextGame = ['RUNNING', 'FINISHED'].includes(nextSession.status) ? await api.request(apiEndpoints.sessions.game(id)) : undefined
    const nextBoard = nextGame?.type === 'JEOPARDY' && nextGame.roundId ? await api.request(apiEndpoints.sessions.displayJeopardy(id)) : undefined
    const nextAuction = nextGame?.type === 'AUCTION' && nextGame.roundId ? await api.request(apiEndpoints.sessions.auction(id)) : undefined
    const nextRoulette = nextGame?.type === 'ROULETTE' && nextGame.roundId ? await api.request(apiEndpoints.sessions.roulette(id)) : undefined
    const nextCase = nextGame?.type === 'CASE' && nextGame.roundId ? await api.request(apiEndpoints.sessions.case(id)) : undefined
    if (stopped) return
    session.value = nextSession; game.value = nextGame; board.value = nextBoard; auction.value = nextAuction; roulette.value = nextRoulette; caseState.value = nextCase
    if (nextGame) offset.value = Date.parse(nextGame.serverNow) - Date.now()
    error.value = ''
  } catch { if (!stopped) error.value = 'Связь потеряна. Восстанавливаем подключение…' }
  finally { if (!stopped) timer = setTimeout(refresh, 1000) }
}
onMounted(() => { clock = setInterval(() => { now.value = Date.now() }, 250); void refresh() })
onBeforeUnmount(() => { stopped = true; clearTimeout(timer); clearTimeout(rouletteRevealTimer); clearTimeout(caseRevealTimer); clearInterval(clock) })
</script>

<template>
  <main class="presentation min-h-dvh bg-canvas px-6 py-8 text-content md:px-12 lg:px-20">
    <p v-if="error" role="alert" class="mb-5 text-lg text-warning">{{ error }}</p>
    <p v-if="!session && !error" role="status" class="text-2xl text-muted">Загружаем игру…</p>
    <template v-if="session">
      <section v-if="session.status === 'LOBBY'" class="mx-auto max-w-7xl text-center">
        <p class="text-3xl text-muted">Присоединяйтесь к игре</p><h1 class="my-6 text-5xl font-bold md:text-7xl">{{ session.code }}</h1>
        <p class="text-2xl">Игроки · {{ session.players.length }}</p><ul class="mt-6 grid grid-cols-2 gap-3 md:grid-cols-4 lg:grid-cols-5"><li v-for="player in session.players" :key="player.id" class="break-words rounded-control bg-surface p-4 text-xl md:text-2xl">{{ player.name }}</li></ul>
      </section>
      <section v-else-if="game?.status === 'FINISHED'" class="mx-auto max-w-6xl text-center"><h1 class="text-5xl font-bold">Игра завершена</h1></section>
      <template v-else-if="game?.roundId">
        <header class="mx-auto flex max-w-7xl flex-wrap items-center justify-between gap-4"><h1 class="break-words text-3xl font-semibold md:text-5xl">{{ game.stageTitle }}</h1><p v-if="game.phase === 'PREPARING' && readySeconds !== null" class="text-3xl tabular-nums" role="timer">Начало через {{ readySeconds }} сек.</p><p v-else-if="game.phase === 'OPEN' && seconds !== null" class="text-3xl tabular-nums" role="timer">{{ seconds }} сек.</p></header>
        <div class="mx-auto mt-8 flex min-h-[65dvh] max-w-7xl flex-col justify-center">
          <section v-if="game.type === 'CASE' && matchingCase" aria-label="Кейс" class="rounded-control bg-surface p-8 text-center md:p-12">
            <template v-if="matchingCase.phase !== 'RESULT'">
              <CaseBox state="idle" size="display" />
              <p class="mt-4 text-3xl" role="status">{{ matchingCase.launchMode === 'HOST' ? 'Ожидаем запуск кейса' : readySeconds ? `Кейс через ${readySeconds} сек.` : 'Запускаем кейс…' }}</p>
            </template>
            <div v-else-if="!caseRevealed" class="flex flex-col items-center" role="status">
              <CaseBox state="spinning" size="display" />
              <p class="mt-4 text-3xl">Кейс крутится…</p>
            </div>
            <div v-else class="case-reveal">
              <CaseBox state="open" :tone="caseTone" size="display" />
              <h2 class="mt-6 text-3xl font-semibold">Результаты кейса</h2>
              <p v-if="!matchingCase.results.length" class="mt-4 text-2xl text-muted">Нет результатов: в раунде не было активных игроков.</p>
              <ul v-else class="mt-6 grid gap-3 md:grid-cols-2">
                <li v-for="result in matchingCase.results" :key="result.playerId" class="rounded-control bg-raised p-5 text-left text-2xl">
                  <p class="break-words font-semibold">{{ result.playerName }} — {{ result.sectorTitle }}</p>
                  <p class="mt-1">{{ signedCase(result.change) }} баллов<span v-if="result.change !== result.baseAmount" class="text-muted"> (с учётом модификатора)</span> · баланс {{ result.balance }}</p>
                </li>
              </ul>
            </div>
          </section>
          <section v-else-if="game.type === 'ROULETTE' && matchingRoulette" aria-label="Рулетка"><RouletteWheel :result="matchingRoulette.result" /><p class="mt-5 text-center text-3xl" role="status">{{ matchingRoulette.result === null ? 'Приём ставок' : rouletteRevealed ? `Выпало: ${rouletteResult}` : 'Колесо вращается…' }}</p></section>
          <section v-else-if="game.type === 'AUCTION' && matchingAuction" class="space-y-5 rounded-control bg-surface p-8 text-center"><h2 class="break-words text-4xl font-semibold">{{ matchingAuction.lot.title }}</h2><p v-if="matchingAuction.lot.description" class="whitespace-pre-wrap break-words text-2xl">{{ matchingAuction.lot.description }}</p><MediaImage v-if="matchingAuction.lot.imageId" class="mx-auto" :path="`/api/sessions/${session.id}/game/images/${matchingAuction.lot.imageId}`" alt="Изображение лота" /><p class="text-3xl">{{ matchingAuction.phase === 'RESULT' ? (matchingAuction.winnerName ? `Победитель: ${matchingAuction.winnerName} · ${matchingAuction.winningBid} баллов` : 'Ставок не было') : `Текущая ставка: ${matchingAuction.currentBid ?? 'пока нет'}` }}</p><p v-if="matchingAuction.leaderName && matchingAuction.phase !== 'RESULT'" class="text-2xl">Лидирует: {{ matchingAuction.leaderName }}</p></section>
          <div v-else-if="matchingBoard?.phase === 'BOARD'" class="overflow-x-auto"><div class="grid min-w-max gap-3" :style="{ gridTemplateColumns: `7rem repeat(${matchingBoard.categories.length}, minmax(12rem, 1fr))` }"><span class="p-4 text-2xl">Баллы</span><strong v-for="category in matchingBoard.categories" :key="category.id" class="break-words rounded-control bg-surface p-4 text-center text-2xl">{{ category.title }}</strong><template v-for="row in boardRows(matchingBoard.categories)" :key="`${row.points}-${row.index}`"><strong class="p-4 text-2xl">{{ row.points }}</strong><span v-for="category in matchingBoard.categories" :key="category.id" class="rounded-control bg-raised p-5 text-center text-3xl">{{ boardQuestion(category, row)?.played ? '✓' : boardQuestion(category, row) ? '?' : '—' }}</span></template></div></div>
          <section v-else-if="game.type !== 'ROULETTE' && game.type !== 'AUCTION' && game.type !== 'CASE' && game.phase !== 'PREPARING' && game.phase !== 'BOARD'" class="rounded-control bg-surface p-8 text-center md:p-12"><BlocksView v-if="Array.isArray(game.question)" :blocks="game.question as ContentBlock[]" emphasis class="presentation-question break-words" /><h2 v-else-if="typeof game.question === 'string'" class="break-words text-4xl font-semibold md:text-6xl">{{ game.question }}</h2><MediaImage v-if="game.image && (game.type === 'MARKET' || game.phase === 'RESULT')" class="mx-auto" :path="`/api/sessions/${session.id}/game/images/${game.image.id}`" alt="Изображение события или ответа" /><p v-if="game.type === 'MARKET' && game.pool !== null" class="mt-4 text-2xl text-muted">Банк: {{ game.pool }} баллов</p><ul v-if="game.options.length" class="mt-8 grid gap-3 md:grid-cols-2"><li v-for="option in game.options" :key="option.position" class="break-words rounded-control bg-raised p-6 text-3xl md:text-4xl">{{ option.text }} <span v-if="game.phase === 'RESULT' && (game.correctOptions?.includes(option.position) || game.correctOption === option.position)">✓</span></li></ul><p v-if="matchingBoard?.respondentName && game.phase !== 'RESULT'" class="mt-5 text-2xl">Отвечает: {{ matchingBoard.respondentName }}</p><p v-if="matchingBoard?.phase === 'RESULT'" class="mt-5 text-2xl">{{ matchingBoard.correct ? '✓ Ответ верный' : '✕ Ответ неверный' }}</p><BlocksView v-if="matchingBoard?.phase === 'RESULT' && Array.isArray(matchingBoard.answer)" :blocks="matchingBoard.answer as ContentBlock[]" class="mt-4 text-2xl" /></section>
          <p v-else-if="game.phase !== 'PREPARING'" class="text-center text-2xl text-muted" role="status">Обновляем состояние игры…</p>
        </div>
      </template>
      <p v-else class="text-3xl" role="status">Сессия завершена.</p>
      <section v-if="game?.leaderDraw && game.phase === 'RESULT' && (game.type !== 'ROULETTE' || rouletteRevealed) && (game.type !== 'CASE' || caseRevealed)" class="mx-auto mt-8 max-w-6xl rounded-control bg-surface p-6 text-center text-2xl" role="status">{{ game.leaderDraw.playerName }} · выпало {{ game.leaderDraw.face }} из {{ game.leaderDraw.sides }}<br>{{ game.leaderDraw.applied ? `Баланс: ${game.leaderDraw.balanceBefore} → ${game.leaderDraw.balanceAfter}` : 'Баланс не изменился' }}</section>
      <section v-if="game?.scores.length && (game.status === 'FINISHED' || (game.phase === 'RESULT' && (game.type !== 'ROULETTE' || rouletteRevealed) && (game.type !== 'CASE' || caseRevealed)))" class="mx-auto mt-10 max-w-6xl"><h2 class="text-center text-3xl font-semibold">Рейтинг</h2><ol class="mt-5 grid gap-3 md:grid-cols-2"><li v-for="(score, index) in game.scores" :key="score.id" class="flex justify-between gap-4 rounded-control bg-surface p-4 text-xl md:text-2xl"><span class="min-w-0 break-words">{{ index + 1 }}. {{ score.name }}</span><span class="shrink-0 tabular-nums">{{ score.balance }}<span v-if="game.phase === 'RESULT' && score.change" class="ml-2 text-sm">({{ score.change > 0 ? '+' : '' }}{{ score.change }})</span></span></li></ol></section>
    </template>
  </main>
</template>

<style scoped>
/* BlocksView supplies its own font size; the shared screen must be readable at a distance. */
.case-reveal { animation: case-reveal-in 320ms ease-out both; }
@keyframes case-reveal-in { from { opacity: 0; transform: translateY(0.5rem); } to { opacity: 1; transform: translateY(0); } }
@media (prefers-reduced-motion: reduce) { .case-reveal { animation: none; } }
.presentation-question :deep(.tiptap-render),
.presentation-question :deep(.prose-content) {
  font-size: clamp(2rem, 3.5vw, 4.5rem);
  line-height: 1.2;
  font-weight: 700;
}
</style>
