<script setup lang="ts">
// Экран презентации игры (общий экран, 1920×1080): поллинг сессии и игры раз в секунду,
// масштабирование фиксированного холста под любой экран, отложенный показ результатов
// рулетки и кейса (сервер уже решил исход, клиент лишь выжидает конец анимации).
import BlocksView from '~/components/content/BlocksView.vue'
import MediaImage from '~/components/content/MediaImage.vue'
import RouletteWheel from '~/components/lobby/RouletteWheel.vue'
import SkinReel from '~/components/lobby/SkinReel.vue'
import { CASE_REEL_DURATION_MS, caseReelItems } from '~/utils/content/case-reel.mjs'
import BrandLogo from '~/components/brand/BrandLogo.vue'
import StatusBadge from '~/components/ui/StatusBadge.vue'
import PlayerAvatar from '~/components/ui/PlayerAvatar.vue'
import InviteQr from '~/components/lobby/InviteQr.vue'
import MarketScale from '~/components/lobby/MarketScale.vue'
import MarketRevealVideo from '~/components/lobby/MarketRevealVideo.vue'
import { useInviteUrl } from '~/composables/lobby/useInviteUrl'
import { useApi } from '~/composables/api/useApi'
import { apiEndpoints, type HostLobbySession, type GameView, type JeopardyView, type AuctionView, type RouletteView, type CaseView } from '~/utils/apiEndpoints'
import { boardRows, boardQuestion } from '~/utils/content/jeopardy-board.mjs'
import { currentDisplaySession, readDisplaySession } from '~/utils/content/display-session.mjs'
import type { ContentBlock } from '~/types/content/card'
import auth from '~/middleware/auth/auth'

definePageMeta({ middleware: auth, layout: false })
useHead({ title: '67 Cards — Презентация игры' })
const route = useRoute()
const api = useApi()
const session = ref<HostLobbySession>()
const inviteUrl = useInviteUrl(session)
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

// Презентация рисуется на фиксированном холсте 1920×1080 и масштабируется под любой экран,
// чтобы все блоки всегда были видны целиком без прокрутки.
const STAGE_WIDTH = 1920
const STAGE_HEIGHT = 1080
const stage = ref<HTMLElement | null>(null)
const viewport = ref({ width: STAGE_WIDTH, height: STAGE_HEIGHT })
const contentHeight = ref(STAGE_HEIGHT)
let stageObserver: ResizeObserver | undefined
const fitScale = computed(() => Math.min(viewport.value.width / STAGE_WIDTH, viewport.value.height / Math.max(contentHeight.value, STAGE_HEIGHT)))
const stageStyle = computed(() => ({
  width: `${STAGE_WIDTH}px`,
  transform: `translate(-50%, -50%) scale(${fitScale.value})`,
}))
function updateViewport() {
  viewport.value = { width: window.innerWidth, height: window.innerHeight }
}
function measureStage() {
  if (stage.value) contentHeight.value = Math.max(stage.value.scrollHeight, STAGE_HEIGHT)
}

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
  if (window.matchMedia('(prefers-reduced-motion: reduce)').matches || !matchingCase.value?.results.length) caseRevealed.value = true
  else caseRevealTimer = setTimeout(() => { caseRevealed.value = true }, CASE_REEL_DURATION_MS)
})
const caseItems = computed(() => caseReelItems(matchingCase.value?.sectors ?? []))
const caseFirstResult = computed(() => matchingCase.value?.results[0])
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
const revealReady = computed(() => game.value?.phase === 'RESULT' && (game.value.type !== 'ROULETTE' || rouletteRevealed.value) && (game.value.type !== 'CASE' || caseRevealed.value))
const showScores = computed(() => Boolean(game.value?.scores.length && (game.value.status === 'FINISHED' || revealReady.value)))
const showLeaderDraw = computed(() => Boolean(game.value?.leaderDraw && revealReady.value))
const leaderDie = computed(() => ['⚀', '⚁', '⚂', '⚃', '⚄', '⚅'][(game.value?.leaderDraw?.face ?? 1) - 1])

async function refresh() {
  const id = String(route.params.id)
  try {
    const { session: nextSession, game: nextGame } = await readDisplaySession(
      currentDisplaySession(session.value, id),
      () => api.request(apiEndpoints.sessions.get(id)),
      () => api.request(apiEndpoints.sessions.game(id)),
    )
    const nextBoard = nextGame?.type === 'JEOPARDY' && nextGame.roundId ? await api.request(apiEndpoints.sessions.displayJeopardy(id)) : undefined
    const nextAuction = nextGame?.type === 'AUCTION' && nextGame.roundId ? await api.request(apiEndpoints.sessions.auction(id)) : undefined
    const nextRoulette = nextGame?.type === 'ROULETTE' && nextGame.roundId ? await api.request(apiEndpoints.sessions.roulette(id)) : undefined
    const nextCase = nextGame?.type === 'CASE' && nextGame.roundId ? await api.request(apiEndpoints.sessions.case(id)) : undefined
    if (stopped || String(route.params.id) !== id) return
    session.value = nextSession; game.value = nextGame; board.value = nextBoard; auction.value = nextAuction; roulette.value = nextRoulette; caseState.value = nextCase
    if (nextGame) offset.value = Date.parse(nextGame.serverNow) - Date.now()
    error.value = ''
    await nextTick()
    measureStage()
  } catch { if (!stopped && String(route.params.id) === id) error.value = 'Связь потеряна. Восстанавливаем подключение…' }
  finally { if (!stopped) timer = setTimeout(refresh, 1000) }
}
watch(() => route.params.id, () => {
  // Контент чужой комнаты не должен оставаться видимым при смене URL сессии.
  session.value = undefined; game.value = undefined; board.value = undefined
  auction.value = undefined; roulette.value = undefined; caseState.value = undefined; error.value = ''
})
onMounted(() => {
  updateViewport()
  window.addEventListener('resize', updateViewport)
  stageObserver = new ResizeObserver(measureStage)
  if (stage.value) stageObserver.observe(stage.value)
  nextTick(measureStage)
  clock = setInterval(() => { now.value = Date.now() }, 250)
  void refresh()
})
onBeforeUnmount(() => {
  stopped = true
  clearTimeout(timer); clearTimeout(rouletteRevealTimer); clearTimeout(caseRevealTimer); clearInterval(clock)
  window.removeEventListener('resize', updateViewport)
  stageObserver?.disconnect()
})
</script>

<template>
  <div class="presentation-viewport fixed inset-0 overflow-hidden bg-canvas text-content">
    <div ref="stage" class="presentation-stage absolute left-1/2 top-1/2 flex min-h-[1080px] w-[1920px] flex-col bg-canvas px-16 py-8" :style="stageStyle">
      <p v-if="error" role="alert" class="mb-4 flex items-center gap-3 rounded-control border-2 border-orange-300 bg-orange-50 px-5 py-3 text-xl font-semibold text-orange-800">
        <span class="grid h-7 w-7 shrink-0 place-items-center rounded-full border-2 border-current text-sm" aria-hidden="true">!</span>
        {{ error }}
      </p>
      <p v-if="!session && !error" role="status" class="text-2xl text-muted">Загружаем игру…</p>

      <template v-if="session">
        <!-- Лобби -->
        <section v-if="session.status === 'LOBBY'" class="flex min-h-0 flex-1 flex-col items-center justify-center text-center">
          <div class="flex justify-center"><BrandLogo /></div>
          <p class="eyebrow mt-5 !text-base">Присоединяйтесь к игре</p>
          <div class="mt-3 flex items-center justify-center gap-8">
            <div class="max-w-full rounded-card border-4 border-navy-600 bg-surface px-8 py-4 shadow-retro-lg">
              <p class="font-display text-7xl leading-none tracking-[0.12em] text-navy-700">{{ session.code }}</p>
            </div>
            <div class="w-44 shrink-0 rounded-card border-2 border-divider bg-white p-2 shadow-retro-sm"><InviteQr :url="inviteUrl" /></div>
          </div>
          <p class="mt-2 text-2xl font-semibold">Отсканируйте QR-код или введите код игры</p>
          <p class="mt-4 text-2xl font-semibold">Игроки · {{ session.players.length }} <span class="font-normal text-muted">/ 30</span></p>
          <ul v-if="session.players.length" class="mt-3 grid w-full max-w-[1560px] grid-cols-6 gap-3">
            <li v-for="player in session.players" :key="player.id" class="flex min-w-0 items-center gap-2.5 rounded-control border-2 border-divider bg-surface px-3 py-2 text-lg font-semibold shadow-retro-sm">
              <PlayerAvatar :avatar="player.avatar" :name="player.name" size="md" highlight />
              <span class="min-w-0 break-words">{{ player.name }}</span>
            </li>
          </ul>
          <p v-else class="mt-3 text-xl text-muted">Игроки скоро появятся — покажите им код на экране.</p>
        </section>

        <!-- Финал или текущий раунд -->
        <template v-else-if="game?.status === 'FINISHED' || game?.roundId">
          <header v-if="game?.status !== 'FINISHED'" class="flex items-center justify-between gap-6">
            <div class="min-w-0">
              <p class="eyebrow !text-base">Этап</p>
              <h1 class="heading-display mt-1 break-words text-4xl">{{ game?.stageTitle }}</h1>
            </div>
            <p v-if="game?.phase === 'PREPARING' && readySeconds !== null" class="inline-flex shrink-0 items-center gap-2 rounded-full border-2 border-navy-600 bg-navy-600 px-5 py-2 font-display text-2xl tabular-nums text-peach-100 shadow-retro" role="timer">Начало через {{ readySeconds }} сек.</p>
            <p v-else-if="game?.phase === 'OPEN' && seconds !== null" class="inline-flex shrink-0 items-center gap-2 rounded-full border-2 border-terracotta-700 bg-brand-primary px-5 py-2 font-display text-2xl tabular-nums text-white shadow-retro" role="timer">{{ seconds }} сек.</p>
          </header>

          <div class="mt-4 flex min-h-0 flex-1 gap-6">
            <div class="flex min-w-0 flex-1 flex-col justify-center gap-4">
              <!-- Финал -->
              <section v-if="game?.status === 'FINISHED'" class="flex flex-col items-center justify-center text-center">
                <div class="flex justify-center"><BrandLogo /></div>
                <h1 class="heading-display mt-6 text-6xl">Игра завершена</h1>
              </section>

              <!-- Кейс -->
              <section v-else-if="game && game.type === 'CASE' && matchingCase" aria-label="Кейс" class="retro-panel text-center">
                <p v-if="matchingCase.phase === 'RESULT' && caseFirstResult" class="mb-2 flex items-center justify-center gap-2 text-xl font-semibold text-muted">
                  <PlayerAvatar :avatar="caseFirstResult.playerAvatar" :name="caseFirstResult.playerName" size="md" highlight />
                  <span>Лента игрока: {{ caseFirstResult.playerName }}</span>
                </p>
                <SkinReel :items="caseItems" :result-id="matchingCase.phase === 'RESULT' ? caseFirstResult?.sectorId : null" display />
                <template v-if="matchingCase.phase !== 'RESULT'">
                  <p class="mt-3 text-3xl" role="status">{{ matchingCase.launchMode === 'HOST' ? 'Ожидаем запуск кейса' : readySeconds ? `Кейс через ${readySeconds} сек.` : 'Запускаем кейс…' }}</p>
                </template>
                <div v-else-if="!caseRevealed" class="flex flex-col items-center" role="status">
                  <p class="mt-3 text-3xl">Кейс крутится…</p>
                </div>
                <div v-else class="case-reveal">
                  <h2 class="heading-display mt-4 text-3xl">Результаты кейса</h2>
                  <p v-if="!matchingCase.results.length" class="mt-3 text-2xl text-muted">Нет результатов: в раунде не было активных игроков.</p>
                  <ul v-else class="mt-4 grid gap-2.5" :class="matchingCase.results.length > 8 ? 'grid-cols-3' : 'grid-cols-2'">
                    <li v-for="result in matchingCase.results" :key="result.playerId" class="rounded-control border-2 border-divider bg-raised p-4 text-left text-xl">
                      <div class="flex items-center gap-3">
                        <PlayerAvatar :avatar="result.playerAvatar" :name="result.playerName" size="md" highlight />
                        <p class="break-words font-bold">{{ result.playerName }} — {{ result.sectorTitle }}</p>
                      </div>
                      <p class="mt-1 text-lg">{{ signedCase(result.change) }} баллов<span v-if="result.change !== result.baseAmount" class="text-muted"> (с учётом модификатора)</span> · баланс {{ result.balance }}</p>
                    </li>
                  </ul>
                </div>
              </section>

              <!-- Рулетка -->
              <section v-else-if="game && game.type === 'ROULETTE' && matchingRoulette" aria-label="Рулетка" class="retro-panel text-center">
                <div class="mx-auto max-w-[760px]"><RouletteWheel :result="matchingRoulette.result" /></div>
                <p class="mt-4 font-display text-3xl" role="status">{{ matchingRoulette.result === null ? 'Приём ставок' : rouletteRevealed ? `Выпало: ${rouletteResult}` : 'Колесо вращается…' }}</p>
              </section>

              <!-- Аукцион -->
              <section v-else-if="game && game.type === 'AUCTION' && matchingAuction" class="retro-panel space-y-4 text-center">
                <StatusBadge tone="navy">Лот{{ matchingAuction.phase === 'RESULT' ? ' · итог' : '' }}</StatusBadge>
                <h2 class="heading-display break-words text-4xl">{{ matchingAuction.lot.title }}</h2>
                <p v-if="matchingAuction.lot.description" class="mx-auto max-w-4xl whitespace-pre-wrap break-words text-2xl leading-8">{{ matchingAuction.lot.description }}</p>
                <MediaImage v-if="matchingAuction.lot.imageId" class="mx-auto" :path="`/api/sessions/${session.id}/game/images/${matchingAuction.lot.imageId}`" alt="Изображение лота" />
                <div v-if="matchingAuction.phase === 'RESULT' && matchingAuction.winnerName" class="flex flex-wrap items-center justify-center gap-3">
                  <PlayerAvatar :avatar="matchingAuction.winnerAvatar" :name="matchingAuction.winnerName" size="lg" highlight />
                  <p class="text-3xl font-semibold">Победитель: {{ matchingAuction.winnerName }} · {{ matchingAuction.winningBid }} баллов</p>
                </div>
                <p v-else class="text-3xl font-semibold">{{ matchingAuction.phase === 'RESULT' ? 'Ставок не было' : `Текущая ставка: ${matchingAuction.currentBid ?? 'пока нет'}` }}</p>
                <p v-if="matchingAuction.leaderName && matchingAuction.phase !== 'RESULT'" class="flex flex-wrap items-center justify-center gap-2 text-2xl text-teal-700">
                  <PlayerAvatar :avatar="matchingAuction.leaderAvatar" :name="matchingAuction.leaderName" size="md" highlight />
                  <span>Лидирует: {{ matchingAuction.leaderName }}</span>
                </p>
              </section>

              <!-- Поле «Своей игры» -->
              <div v-else-if="matchingBoard?.phase === 'BOARD'" class="overflow-x-auto rounded-card border-2 border-divider bg-surface p-3 shadow-retro">
                <p class="mb-3 flex flex-wrap items-center justify-center gap-2 text-center text-2xl font-semibold" role="status">
                  <PlayerAvatar v-if="matchingBoard.selectionMode === 'ROUND_ROBIN' && matchingBoard.selectorName" :avatar="matchingBoard.selectorAvatar" :name="matchingBoard.selectorName" size="md" highlight />
                  <span>{{ matchingBoard.selectionMode === 'VOTE' ? `Голосование за вопрос · ${matchingBoard.votes} / ${matchingBoard.voters}` : matchingBoard.selectionMode === 'ROUND_ROBIN' ? (matchingBoard.selectorName ? `Вопрос выбирает ${matchingBoard.selectorName}` : 'Ожидаем игрока для выбора вопроса') : 'Ведущий выбирает вопрос' }}</span>
                </p>
                <div
                  class="grid w-full gap-2"
                  :style="{
                    gridTemplateColumns: `minmax(4rem, 7rem) repeat(${matchingBoard.categories.length}, minmax(0, 1fr))`,
                    minWidth: matchingBoard.categories.length > 6 ? `${matchingBoard.categories.length * 8.5 + 6}rem` : undefined,
                  }"
                >
                  <span class="sticky left-0 z-10 flex items-center justify-center bg-surface p-2 font-display text-xl text-muted">Баллы</span>
                  <strong v-for="category in matchingBoard.categories" :key="category.id" class="flex min-h-14 items-center justify-center break-words rounded-control border-2 border-navy-700 bg-navy-600 p-2.5 text-center font-display text-xl font-normal leading-tight text-peach-100 hyphens-auto" :title="category.title">{{ category.title }}</strong>
                  <template v-for="row in boardRows(matchingBoard.categories)" :key="`${row.points}-${row.index}`">
                    <strong class="sticky left-0 z-10 flex min-h-12 items-center justify-center bg-surface p-2 font-display text-xl tabular-nums text-brand-primary">{{ row.points }}</strong>
                    <span v-for="category in matchingBoard.categories" :key="category.id" class="flex min-h-12 items-center justify-center rounded-control border-2 border-divider bg-peach-100 p-2 text-center font-display text-2xl text-navy-700">{{ boardQuestion(category, row)?.played ? '✓' : boardQuestion(category, row) ? '?' : '—' }}</span>
                  </template>
                </div>
              </div>

              <!-- Видео доступно презентации только после команды ведущего. -->
              <MarketRevealVideo v-else-if="game && game.type === 'MARKET' && game.phase === 'AWAIT_RESULT' && game.marketVideoStarted && game.marketVideoId" :session-id="session.id" :round-id="game.roundId ?? ''" :video-id="game.marketVideoId" @completed="game = $event" />

              <!-- Викторина, рынок, вопрос «Своей игры» -->
              <section v-else-if="game && game.type !== 'ROULETTE' && game.type !== 'AUCTION' && game.type !== 'CASE' && game.phase !== 'PREPARING' && game.phase !== 'BOARD'" class="retro-panel p-7 text-center">
                <BlocksView v-if="Array.isArray(game.question)" :blocks="game.question as ContentBlock[]" emphasis class="presentation-question break-words" />
                <h2 v-else-if="typeof game.question === 'string'" class="heading-display break-words text-5xl">{{ game.question }}</h2>
                <MediaImage v-if="game.image && (game.type === 'MARKET' || game.phase === 'RESULT')" class="mx-auto" :path="`/api/sessions/${session.id}/game/images/${game.image.id}`" alt="Изображение события или ответа" />
                <MarketScale v-if="game.type === 'MARKET' && game.marketStats?.visibleToPlayers" class="mt-5 text-left" :stats="game.marketStats" :options="game.options" display />
                <ul v-if="game.options.length" class="mt-5 grid grid-cols-2 gap-3">
                  <li v-for="option in game.options" :key="option.position" class="flex items-center justify-between gap-3 break-words rounded-control border-2 p-5 text-left text-3xl" :class="game.phase === 'RESULT' && (game.correctOptions?.includes(option.position) || game.correctOption === option.position) ? 'border-sage-500 bg-sage-50 text-sage-900' : 'border-divider bg-raised'">
                    <span class="min-w-0 break-words">{{ option.text }}</span>
                    <span v-if="game.phase === 'RESULT' && (game.correctOptions?.includes(option.position) || game.correctOption === option.position)" class="shrink-0 text-4xl text-sage-700" aria-label="Верный вариант">✓</span>
                  </li>
                </ul>
                <div v-if="matchingBoard?.respondentName && game.phase !== 'RESULT'" class="mt-4 flex flex-wrap items-center justify-center gap-3 text-2xl">
                  <PlayerAvatar :avatar="matchingBoard.respondentAvatar" :name="matchingBoard.respondentName" size="md" highlight />
                  <p>Отвечает: <strong>{{ matchingBoard.respondentName }}</strong></p>
                </div>
                <p v-if="matchingBoard?.phase === 'RESULT'" class="mt-4 text-2xl font-bold" :class="matchingBoard.correct ? 'text-sage-700' : 'text-danger'">{{ matchingBoard.correct ? '✓ Ответ верный' : '✕ Ответ неверный' }}</p>
                <BlocksView v-if="matchingBoard?.phase === 'RESULT' && Array.isArray(matchingBoard.answer)" :blocks="matchingBoard.answer as ContentBlock[]" class="mt-3 text-2xl" />
              </section>

              <p v-else-if="game && game.phase !== 'PREPARING'" class="text-center text-2xl text-muted" role="status">Обновляем состояние игры…</p>
            </div>

            <!-- Боковая колонка итогов раунда -->
            <aside v-if="showScores || showLeaderDraw" class="flex w-[760px] shrink-0 flex-col gap-4">
              <!-- Бросок кубика лидера -->
              <section v-if="showLeaderDraw && game?.leaderDraw" class="flex items-center gap-4 rounded-card border-2 border-divider bg-surface px-5 py-4 shadow-retro" role="status">
                <span class="grid h-14 w-14 shrink-0 place-items-center rounded-2xl border-2 border-navy-600 bg-peach-100 font-display text-3xl text-navy-700" aria-hidden="true">{{ leaderDie }}</span>
                <div class="min-w-0">
                  <p class="flex flex-wrap items-center gap-2 text-xl font-bold">
                    <PlayerAvatar :avatar="game.leaderDraw.playerAvatar" :name="game.leaderDraw.playerName" size="md" highlight />
                    <span class="min-w-0 break-words">{{ game.leaderDraw.playerName }} · выпало {{ game.leaderDraw.face }} из {{ game.leaderDraw.sides }}</span>
                  </p>
                  <p class="mt-0.5 text-base text-muted">{{ game.leaderDraw.applied ? `Баланс: ${game.leaderDraw.balanceBefore} → ${game.leaderDraw.balanceAfter}` : 'Баланс не изменился' }}</p>
                </div>
              </section>

              <!-- Рейтинг -->
              <section v-if="showScores && game" class="flex min-h-0 flex-1 flex-col rounded-card border-2 border-divider bg-surface p-5 shadow-retro">
                <h2 class="heading-display text-center text-2xl">Рейтинг</h2>
                <ol class="mt-3 grid flex-1 content-start gap-2" :class="game.scores.length > 12 ? 'grid-cols-3' : 'grid-cols-2'">
                  <li v-for="(score, index) in game.scores" :key="score.id" class="flex min-w-0 items-center justify-between gap-2 rounded-control border-2 border-divider bg-raised px-2.5 py-2 shadow-retro-sm">
                    <span class="flex min-w-0 items-center gap-2">
                      <PlayerAvatar :avatar="score.avatar" :name="score.name" size="sm" :highlight="index === 0" />
                      <span class="grid h-6 w-6 shrink-0 place-items-center rounded-full font-display text-xs" :class="index === 0 ? 'bg-brand-primary text-white' : 'bg-surface text-navy-700'" aria-hidden="true">{{ index + 1 }}</span>
                      <span class="min-w-0 break-words text-sm font-semibold leading-tight">{{ score.name }}</span>
                    </span>
                    <span class="shrink-0 text-sm font-semibold tabular-nums">{{ score.balance }}<span v-if="game.phase === 'RESULT' && score.change" class="ml-1 text-xs font-normal text-muted">({{ score.change > 0 ? '+' : '' }}{{ score.change }})</span></span>
                  </li>
                </ol>
              </section>
            </aside>
          </div>
        </template>

        <p v-else class="text-3xl" role="status">Сессия завершена.</p>
      </template>
    </div>
  </div>
</template>

<style scoped>
/* BlocksView supplies its own font size; the shared screen must be readable at a distance. */
.case-reveal { animation: case-reveal-in 320ms ease-out both; }
@keyframes case-reveal-in { from { opacity: 0; transform: translateY(0.5rem); } to { opacity: 1; transform: translateY(0); } }
@media (prefers-reduced-motion: reduce) { .case-reveal { animation: none; } }
.presentation-question :deep(.tiptap-render),
.presentation-question :deep(.prose-content) {
  font-size: 3.75rem;
  line-height: 1.18;
  font-weight: 700;
}
</style>
