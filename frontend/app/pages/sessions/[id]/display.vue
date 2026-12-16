<script setup lang="ts">
import BlocksView from '~/components/content/BlocksView.vue'
import MediaImage from '~/components/content/MediaImage.vue'
import RoulettePanel from '~/components/lobby/RoulettePanel.vue'
import { useApi } from '~/composables/api/useApi'
import { apiEndpoints, type HostLobbySession, type GameView, type JeopardyView, type AuctionView } from '~/utils/apiEndpoints'
import { boardRows, boardQuestion } from '~/utils/content/jeopardy-board.mjs'
import type { ContentBlock } from '~/types/content/card'
import auth from '~/middleware/auth/auth'

definePageMeta({ middleware: auth })
useHead({ title: '67 Cards — Общий экран' })
const route = useRoute()
const api = useApi()
const session = ref<HostLobbySession>()
const game = ref<GameView>()
const board = ref<JeopardyView>()
const auction = ref<AuctionView>()
const error = ref('')
let timer: ReturnType<typeof setTimeout> | undefined
let stopped = false
async function refresh() {
  try {
    const id = String(route.params.id)
    const nextSession = await api.request(apiEndpoints.sessions.get(id))
    const nextGame = ['RUNNING', 'FINISHED'].includes(nextSession.status) ? await api.request(apiEndpoints.sessions.game(id)) : undefined
    const nextBoard = nextGame?.type === 'JEOPARDY' && nextGame.roundId ? await api.request(apiEndpoints.sessions.displayJeopardy(id)) : undefined
    const nextAuction = nextGame?.type === 'AUCTION' && nextGame.roundId ? await api.request(apiEndpoints.sessions.auction(id)) : undefined
    if (stopped) return
    session.value = nextSession; game.value = nextGame; board.value = nextBoard; auction.value = nextAuction; error.value = ''
  } catch { if (!stopped) error.value = 'Связь потеряна или доступ закрыт. Повторяем подключение…' }
  finally { if (!stopped) timer = setTimeout(refresh, 2000) }
}
onMounted(refresh)
onBeforeUnmount(() => { stopped = true; clearTimeout(timer) })
</script>

<template>
  <main class="min-h-screen bg-canvas p-6 text-foreground md:p-12">
    <h1 class="text-3xl font-semibold md:text-5xl">Общий экран</h1>
    <p v-if="error" role="alert" class="mt-4 text-danger">{{ error }}</p>
    <p v-if="!session && !error" role="status" class="mt-6">Загружаем игру…</p>
    <template v-if="session">
      <section v-if="session.status === 'LOBBY'" class="mt-8">
        <p class="text-2xl">Ожидаем начала игры</p><p class="my-5 text-4xl">Код: {{ session.code }}</p>
        <h2 class="text-2xl">Игроки · {{ session.players.length }}</h2><ul class="mt-4 grid gap-3 md:grid-cols-3"><li v-for="player in session.players" :key="player.id" class="rounded-control bg-surface p-4 text-2xl">{{ player.name }}</li></ul>
      </section>
      <template v-else-if="game">
        <h2 class="mt-8 text-3xl font-semibold">{{ game.stageTitle }}</h2>
        <RoulettePanel v-if="game.type === 'ROULETTE' && game.roundId" :session-id="session.id" host display />
        <section v-else-if="auction" class="mt-6 rounded-control bg-surface p-6 text-2xl">
          <h3 class="break-words">{{ auction.lot.title }}</h3>
          <p class="whitespace-pre-wrap break-words">{{ auction.lot.description }}</p>
          <p class="break-words">Награда: {{ auction.lot.reward }}</p>
          <MediaImage v-if="auction.lot.imageId" :path="`/api/sessions/${session.id}/game/images/${auction.lot.imageId}`" alt="Изображение лота" />
          <p v-if="auction.phase === 'PREPARING'" role="status">Торги скоро откроются</p>
          <p>Начальная цена: {{ auction.lot.startPrice }} баллов</p>
          <p>Текущая ставка: {{ auction.currentBid ?? 'пока нет' }}</p>
          <p v-if="auction.leaderName" class="break-words">Лидирует: {{ auction.leaderName }}</p>
          <p v-if="auction.phase === 'RESULT'">{{ auction.winnerName ? `Победитель: ${auction.winnerName} · ставка ${auction.winningBid} баллов` : 'Ставок не было — лот пропущен' }}</p>
        </section>
        <div v-else-if="board?.phase === 'BOARD'" class="mt-6 overflow-x-auto"><div class="grid min-w-max gap-2" :style="{ gridTemplateColumns: `6rem repeat(${board.categories.length}, minmax(12rem, 1fr))` }"><span>Баллы</span><strong v-for="category in board.categories" :key="category.id" class="rounded-control bg-surface p-4 text-center text-xl">{{ category.title }}</strong><template v-for="row in boardRows(board.categories)" :key="`${row.points}-${row.index}`"><strong class="p-4 text-xl">{{ row.points }}</strong><span v-for="category in board.categories" :key="category.id" class="rounded-control bg-surface p-4 text-center text-xl">{{ boardQuestion(category, row)?.played ? '✓ Сыграно' : boardQuestion(category, row) ? '?' : '—' }}</span></template></div></div>
        <section v-else class="mt-6 rounded-control bg-surface p-6"><p v-if="game.phase === 'PREPARING'" class="text-2xl">Приготовьтесь к вопросу</p><BlocksView v-if="Array.isArray(game.question)" :blocks="game.question as ContentBlock[]" emphasis class="text-3xl" /><ul v-if="game.options.length" class="mt-6 grid gap-3 md:grid-cols-2"><li v-for="option in game.options" :key="option.position" class="rounded-control bg-raised p-4 text-2xl">{{ option.text }} <span v-if="game.phase === 'RESULT' && (game.correctOptions?.includes(option.position) || game.correctOption === option.position)">✓</span></li></ul><p v-if="board?.respondentName && board.phase !== 'RESULT'" class="mt-5 text-2xl">Отвечает: {{ board.respondentName }}</p><p v-if="board?.phase === 'RESULT'" class="mt-5 text-2xl">{{ board.correct ? '✓ Ответ верный' : '✕ Ответ неверный' }}</p><BlocksView v-if="board?.phase === 'RESULT' && Array.isArray(board.answer)" :blocks="board.answer as ContentBlock[]" class="mt-4 text-2xl" /><MediaImage v-if="game.image && game.phase === 'RESULT'" :path="`/api/sessions/${session.id}/game/images/${game.image.id}`" alt="Изображение ответа" /></section>
        <section v-if="game.scores.length" class="mt-8"><h2 class="text-2xl">Рейтинг</h2><ol class="mt-3 grid gap-2 md:grid-cols-2"><li v-for="score in game.scores" :key="score.id" class="rounded-control bg-surface p-3 text-xl">{{ score.name }} — {{ score.balance }}</li></ol></section>
      </template><p v-else class="mt-8 text-2xl">Сессия завершена.</p>
    </template>
  </main>
</template>
