<script setup lang="ts">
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
    <p v-if="error" role="alert" class="mx-auto mb-5 flex max-w-7xl items-center gap-3 rounded-control border-2 border-orange-300 bg-orange-50 px-4 py-3 text-lg font-semibold text-orange-800">
      <span class="grid h-7 w-7 shrink-0 place-items-center rounded-full border-2 border-current text-sm" aria-hidden="true">!</span>
      {{ error }}
    </p>
    <p v-if="!session && !error" role="status" class="text-2xl text-muted">Загружаем игру…</p>

    <template v-if="session">
      <!-- Лобби -->
      <section v-if="session.status === 'LOBBY'" class="mx-auto max-w-6xl text-center">
        <div class="flex justify-center"><BrandLogo /></div>
        <p class="eyebrow mt-8 !text-base">Присоединяйтесь к игре</p>
        <div class="mt-4 flex flex-col items-center justify-center gap-5 sm:flex-row sm:gap-8">
          <div class="max-w-full rounded-card border-4 border-navy-600 bg-surface px-5 py-5 shadow-retro-lg sm:px-10">
            <p class="font-display text-5xl leading-none tracking-[0.12em] text-navy-700 sm:text-7xl lg:text-8xl">{{ session.code }}</p>
          </div>
          <div class="w-48 shrink-0 rounded-card border-2 border-divider bg-white p-2 shadow-retro-sm sm:w-56 lg:w-64"><InviteQr :url="inviteUrl" /></div>
        </div>
        <p class="mt-2 text-xl font-semibold">Отсканируйте QR-код или введите код игры</p>
        <p class="mt-6 text-2xl font-semibold">Игроки · {{ session.players.length }} <span class="font-normal text-muted">/ 30</span></p>
        <ul v-if="session.players.length" class="mt-6 grid grid-cols-2 gap-3 md:grid-cols-4 lg:grid-cols-5">
          <li v-for="player in session.players" :key="player.id" class="flex items-center gap-3 break-words rounded-control border-2 border-divider bg-surface px-4 py-3 text-xl font-semibold shadow-retro-sm md:text-2xl">
            <PlayerAvatar :avatar="player.avatar" :name="player.name" size="lg" highlight />
            <span class="min-w-0 break-words">{{ player.name }}</span>
          </li>
        </ul>
        <p v-else class="mt-6 text-xl text-muted">Игроки скоро появятся — покажите им код на экране.</p>
      </section>

      <!-- Финал -->
      <section v-else-if="game?.status === 'FINISHED'" class="mx-auto max-w-6xl text-center">
        <div class="flex justify-center"><BrandLogo /></div>
        <p class="eyebrow mt-10 !text-lg">Мероприятие завершено</p>
        <h1 class="heading-display mt-2 text-5xl md:text-7xl">Игра завершена</h1>
      </section>

      <!-- Текущий раунд -->
      <template v-else-if="game?.roundId">
        <header class="mx-auto flex max-w-7xl flex-wrap items-center justify-between gap-4">
          <div class="min-w-0">
            <p class="eyebrow !text-base">Этап</p>
            <h1 class="heading-display mt-1 break-words text-3xl md:text-5xl">{{ game.stageTitle }}</h1>
          </div>
          <p v-if="game.phase === 'PREPARING' && readySeconds !== null" class="inline-flex items-center gap-2 rounded-full border-2 border-navy-600 bg-navy-600 px-5 py-2.5 font-display text-2xl tabular-nums text-peach-100 shadow-retro md:text-3xl" role="timer">Начало через {{ readySeconds }} сек.</p>
          <p v-else-if="game.phase === 'OPEN' && seconds !== null" class="inline-flex items-center gap-2 rounded-full border-2 border-terracotta-700 bg-brand-primary px-5 py-2.5 font-display text-2xl tabular-nums text-white shadow-retro md:text-3xl" role="timer">{{ seconds }} сек.</p>
        </header>

        <div class="mx-auto mt-8 flex min-h-[65dvh] max-w-7xl flex-col justify-center">
          <!-- Кейс -->
          <section v-if="game.type === 'CASE' && matchingCase" aria-label="Кейс" class="retro-panel text-center md:p-12">
            <p v-if="matchingCase.phase === 'RESULT' && caseFirstResult" class="mb-3 flex items-center justify-center gap-2 text-xl font-semibold text-muted">
              <PlayerAvatar :avatar="caseFirstResult.playerAvatar" :name="caseFirstResult.playerName" size="md" highlight />
              <span>Лента игрока: {{ caseFirstResult.playerName }}</span>
            </p>
            <SkinReel :items="caseItems" :result-id="matchingCase.phase === 'RESULT' ? caseFirstResult?.sectorId : null" display />
            <template v-if="matchingCase.phase !== 'RESULT'">
              <p class="mt-4 text-3xl" role="status">{{ matchingCase.launchMode === 'HOST' ? 'Ожидаем запуск кейса' : readySeconds ? `Кейс через ${readySeconds} сек.` : 'Запускаем кейс…' }}</p>
            </template>
            <div v-else-if="!caseRevealed" class="flex flex-col items-center" role="status">
              <p class="mt-4 text-3xl">Кейс крутится…</p>
            </div>
            <div v-else class="case-reveal">
              <h2 class="heading-display mt-6 text-3xl">Результаты кейса</h2>
              <p v-if="!matchingCase.results.length" class="mt-4 text-2xl text-muted">Нет результатов: в раунде не было активных игроков.</p>
              <ul v-else class="mt-6 grid gap-3 md:grid-cols-2">
                <li v-for="result in matchingCase.results" :key="result.playerId" class="rounded-control border-2 border-divider bg-raised p-5 text-left text-2xl">
                  <div class="flex items-center gap-3">
                    <PlayerAvatar :avatar="result.playerAvatar" :name="result.playerName" size="lg" highlight />
                    <p class="break-words font-bold">{{ result.playerName }} — {{ result.sectorTitle }}</p>
                  </div>
                  <p class="mt-1">{{ signedCase(result.change) }} баллов<span v-if="result.change !== result.baseAmount" class="text-muted"> (с учётом модификатора)</span> · баланс {{ result.balance }}</p>
                </li>
              </ul>
            </div>
          </section>

          <!-- Рулетка: сцена колеса Three.js не меняется, только оформление вокруг -->
          <section v-else-if="game.type === 'ROULETTE' && matchingRoulette" aria-label="Рулетка" class="retro-panel text-center">
            <RouletteWheel :result="matchingRoulette.result" />
            <p class="mt-5 font-display text-3xl" role="status">{{ matchingRoulette.result === null ? 'Приём ставок' : rouletteRevealed ? `Выпало: ${rouletteResult}` : 'Колесо вращается…' }}</p>
          </section>

          <!-- Аукцион -->
          <section v-else-if="game.type === 'AUCTION' && matchingAuction" class="retro-panel space-y-5 text-center md:p-12">
            <StatusBadge tone="navy">Лот{{ matchingAuction.phase === 'RESULT' ? ' · итог' : '' }}</StatusBadge>
            <h2 class="heading-display break-words text-4xl">{{ matchingAuction.lot.title }}</h2>
            <p v-if="matchingAuction.lot.description" class="mx-auto max-w-4xl whitespace-pre-wrap break-words text-2xl leading-9">{{ matchingAuction.lot.description }}</p>
            <MediaImage v-if="matchingAuction.lot.imageId" class="mx-auto" :path="`/api/sessions/${session.id}/game/images/${matchingAuction.lot.imageId}`" alt="Изображение лота" />
            <div v-if="matchingAuction.phase === 'RESULT' && matchingAuction.winnerName" class="flex flex-wrap items-center justify-center gap-3">
              <PlayerAvatar :avatar="matchingAuction.winnerAvatar" :name="matchingAuction.winnerName" size="xl" highlight />
              <p class="text-3xl font-semibold">Победитель: {{ matchingAuction.winnerName }} · {{ matchingAuction.winningBid }} баллов</p>
            </div>
            <p v-else class="text-3xl font-semibold">{{ matchingAuction.phase === 'RESULT' ? 'Ставок не было' : `Текущая ставка: ${matchingAuction.currentBid ?? 'пока нет'}` }}</p>
            <p v-if="matchingAuction.leaderName && matchingAuction.phase !== 'RESULT'" class="flex flex-wrap items-center justify-center gap-2 text-2xl text-teal-700">
              <PlayerAvatar :avatar="matchingAuction.leaderAvatar" :name="matchingAuction.leaderName" size="lg" highlight />
              <span>Лидирует: {{ matchingAuction.leaderName }}</span>
            </p>
          </section>

          <!-- Поле «Своей игры» -->
          <div v-else-if="matchingBoard?.phase === 'BOARD'" class="overflow-x-auto rounded-card border-2 border-divider bg-surface p-4 shadow-retro">
            <p class="mb-4 flex flex-wrap items-center justify-center gap-2 text-center text-2xl font-semibold" role="status">
              <PlayerAvatar v-if="matchingBoard.selectionMode === 'ROUND_ROBIN' && matchingBoard.selectorName" :avatar="matchingBoard.selectorAvatar" :name="matchingBoard.selectorName" size="md" highlight />
              <span>{{ matchingBoard.selectionMode === 'VOTE' ? `Голосование за вопрос · ${matchingBoard.votes} / ${matchingBoard.voters}` : matchingBoard.selectionMode === 'ROUND_ROBIN' ? (matchingBoard.selectorName ? `Вопрос выбирает ${matchingBoard.selectorName}` : 'Ожидаем игрока для выбора вопроса') : 'Ведущий выбирает вопрос' }}</span>
            </p>
            <div
              class="grid w-full gap-2 lg:gap-3"
              :style="{
                gridTemplateColumns: `minmax(3.5rem, 6rem) repeat(${matchingBoard.categories.length}, minmax(0, 1fr))`,
                minWidth: matchingBoard.categories.length > 6 ? `${matchingBoard.categories.length * 8.5 + 6}rem` : undefined,
              }"
            >
              <span class="sticky left-0 z-10 flex items-center justify-center bg-surface p-2 font-display text-lg text-muted lg:text-2xl">Баллы</span>
              <strong v-for="category in matchingBoard.categories" :key="category.id" class="flex min-h-16 items-center justify-center break-words rounded-control border-2 border-navy-700 bg-navy-600 p-2 text-center font-display text-lg font-normal leading-tight text-peach-100 hyphens-auto md:p-3 md:text-xl lg:p-4 lg:text-2xl" :title="category.title">{{ category.title }}</strong>
              <template v-for="row in boardRows(matchingBoard.categories)" :key="`${row.points}-${row.index}`">
                <strong class="sticky left-0 z-10 flex min-h-14 items-center justify-center bg-surface p-2 font-display text-lg tabular-nums text-brand-primary md:text-xl lg:min-h-20 lg:p-4 lg:text-2xl">{{ row.points }}</strong>
                <span v-for="category in matchingBoard.categories" :key="category.id" class="flex min-h-14 items-center justify-center rounded-control border-2 border-divider bg-peach-100 p-2 text-center font-display text-2xl text-navy-700 md:text-3xl lg:min-h-20 lg:p-5 lg:text-3xl">{{ boardQuestion(category, row)?.played ? '✓' : boardQuestion(category, row) ? '?' : '—' }}</span>
              </template>
            </div>
          </div>

          <!-- Видео доступно презентации только после команды ведущего. -->
          <MarketRevealVideo v-else-if="game.type === 'MARKET' && game.phase === 'AWAIT_RESULT' && game.marketVideoStarted && game.marketVideoId" :session-id="session.id" :round-id="game.roundId" :video-id="game.marketVideoId" @completed="game = $event" />

          <!-- Викторина, рынок, вопрос «Своей игры» -->
          <section v-else-if="game.type !== 'ROULETTE' && game.type !== 'AUCTION' && game.type !== 'CASE' && game.phase !== 'PREPARING' && game.phase !== 'BOARD'" class="retro-panel p-8 text-center md:p-12">
            <BlocksView v-if="Array.isArray(game.question)" :blocks="game.question as ContentBlock[]" emphasis class="presentation-question break-words" />
            <h2 v-else-if="typeof game.question === 'string'" class="heading-display break-words text-4xl md:text-6xl">{{ game.question }}</h2>
            <MediaImage v-if="game.image && (game.type === 'MARKET' || game.phase === 'RESULT')" class="mx-auto" :path="`/api/sessions/${session.id}/game/images/${game.image.id}`" alt="Изображение события или ответа" />
            <MarketScale v-if="game.type === 'MARKET' && game.marketStats?.visibleToPlayers" class="mt-6 text-left" :stats="game.marketStats" :options="game.options" display />
            <ul v-if="game.options.length" class="mt-8 grid gap-3 md:grid-cols-2">
              <li v-for="option in game.options" :key="option.position" class="flex items-center justify-between gap-3 break-words rounded-control border-2 p-6 text-left text-3xl md:text-4xl" :class="game.phase === 'RESULT' && (game.correctOptions?.includes(option.position) || game.correctOption === option.position) ? 'border-sage-500 bg-sage-50 text-sage-900' : 'border-divider bg-raised'">
                <span class="min-w-0 break-words">{{ option.text }}</span>
                <span v-if="game.phase === 'RESULT' && (game.correctOptions?.includes(option.position) || game.correctOption === option.position)" class="shrink-0 text-4xl text-sage-700" aria-label="Верный вариант">✓</span>
              </li>
            </ul>
            <div v-if="matchingBoard?.respondentName && game.phase !== 'RESULT'" class="mt-5 flex flex-wrap items-center justify-center gap-3 text-2xl">
              <PlayerAvatar :avatar="matchingBoard.respondentAvatar" :name="matchingBoard.respondentName" size="lg" highlight />
              <p>Отвечает: <strong>{{ matchingBoard.respondentName }}</strong></p>
            </div>
            <p v-if="matchingBoard?.phase === 'RESULT'" class="mt-5 text-2xl font-bold" :class="matchingBoard.correct ? 'text-sage-700' : 'text-danger'">{{ matchingBoard.correct ? '✓ Ответ верный' : '✕ Ответ неверный' }}</p>
            <BlocksView v-if="matchingBoard?.phase === 'RESULT' && Array.isArray(matchingBoard.answer)" :blocks="matchingBoard.answer as ContentBlock[]" class="mt-4 text-2xl" />
          </section>

          <p v-else-if="game.phase !== 'PREPARING'" class="text-center text-2xl text-muted" role="status">Обновляем состояние игры…</p>
        </div>
      </template>

      <p v-else class="text-3xl" role="status">Сессия завершена.</p>

      <!-- Бросок кубика лидера -->
      <section v-if="game?.leaderDraw && game.phase === 'RESULT' && (game.type !== 'ROULETTE' || rouletteRevealed) && (game.type !== 'CASE' || caseRevealed)" class="mx-auto mt-8 max-w-6xl rounded-card border-2 border-divider bg-surface p-6 text-center text-2xl shadow-retro" role="status">
        <span class="mb-2 inline-grid h-16 w-16 place-items-center rounded-2xl border-2 border-navy-600 bg-peach-100 font-display text-4xl text-navy-700" aria-hidden="true">{{ ['⚀', '⚁', '⚂', '⚃', '⚄', '⚅'][game.leaderDraw.face - 1] }}</span>
        <div class="flex flex-wrap items-center justify-center gap-3">
          <PlayerAvatar :avatar="game.leaderDraw.playerAvatar" :name="game.leaderDraw.playerName" size="xl" highlight />
          <p class="font-bold">{{ game.leaderDraw.playerName }} · выпало {{ game.leaderDraw.face }} из {{ game.leaderDraw.sides }}</p>
        </div>
        <p class="mt-1">{{ game.leaderDraw.applied ? `Баланс: ${game.leaderDraw.balanceBefore} → ${game.leaderDraw.balanceAfter}` : 'Баланс не изменился' }}</p>
      </section>

      <!-- Рейтинг -->
      <section v-if="game?.scores.length && (game.status === 'FINISHED' || (game.phase === 'RESULT' && (game.type !== 'ROULETTE' || rouletteRevealed) && (game.type !== 'CASE' || caseRevealed)))" class="mx-auto mt-10 max-w-6xl">
        <h2 class="heading-display text-center text-3xl md:text-4xl">Рейтинг</h2>
        <ol class="mt-5 grid gap-3 md:grid-cols-2">
          <li v-for="(score, index) in game.scores" :key="score.id" class="flex items-center justify-between gap-4 rounded-control border-2 border-divider bg-surface p-4 text-xl shadow-retro-sm md:text-2xl">
            <span class="flex min-w-0 items-center gap-3">
              <PlayerAvatar :avatar="score.avatar" :name="score.name" size="lg" :highlight="index === 0" />
              <span class="grid h-9 w-9 shrink-0 place-items-center rounded-full font-display text-base" :class="index === 0 ? 'bg-brand-primary text-white' : 'bg-raised text-navy-700'" aria-hidden="true">{{ index + 1 }}</span>
              <span class="min-w-0 break-words">{{ score.name }}</span>
            </span>
            <span class="shrink-0 font-semibold tabular-nums">{{ score.balance }}<span v-if="game.phase === 'RESULT' && score.change" class="ml-2 text-sm font-normal text-muted">({{ score.change > 0 ? '+' : '' }}{{ score.change }})</span></span>
          </li>
        </ol>
      </section>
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
