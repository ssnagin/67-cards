<script setup lang="ts">
import BlocksView from '~/components/content/BlocksView.vue'
import MediaImage from '~/components/content/MediaImage.vue'
import { boardRows as makeBoardRows, boardQuestion } from '~/utils/content/jeopardy-board.mjs'
import StatusBadge from '~/components/ui/StatusBadge.vue'
import PlayerAvatar from '~/components/ui/PlayerAvatar.vue'
import { useApi } from '~/composables/api/useApi'
import { apiEndpoints, type GameView, type JeopardyView } from '~/utils/apiEndpoints'
import type { ContentBlock } from '~/types/content/card'

// Панель «Своей игры» в лобби: поллинг состояния поля (2 с), выбор вопроса,
// приём готовности игроков и оценка ответа ведущим. Отсчёты — по серверным часам
// (поправка clockOffset от serverNow).
const props = defineProps<{ sessionId: string; game: GameView; host?: boolean; token?: string; disconnected?: boolean }>()
const emit = defineEmits<{ updated: [game: GameView] }>()
const api = useApi()
const state = ref<JeopardyView>()
const error = ref('')
const busy = ref(false)
const readyPosition = ref<number | null>(null)
const confirmation = ref<boolean | null>(null)
const confirmClose = ref(false)
const now = ref(Date.now())
const clockOffset = ref(0)
let clock: ReturnType<typeof setInterval> | undefined
watch(() => props.game.serverNow, value => { clockOffset.value = Date.parse(value) - Date.now() }, { immediate: true })
const opensIn = computed(() => props.game.opensAt ? Math.max(0, Math.ceil((Date.parse(props.game.opensAt) - now.value - clockOffset.value) / 1000)) : 0)
const closesIn = computed(() => props.game.deadline ? Math.max(0, Math.ceil((Date.parse(props.game.deadline) - now.value - clockOffset.value) / 1000)) : 0)
const matchingGame = computed(() => {
  const current = state.value
  if (!current || current.roundId !== props.game.roundId || !props.game.phase) return false
  if (current.phase === props.game.phase) return true
  // Снимок вопроса приходит с опросом игры раньше, чем эта панель доопросит своё
  // поле: локальная фаза PREPARING при уже продвинутой удалённой — допустимый
  // промежуток, чтобы не мигать «Обновляем вопрос…» на каждый переход фазы.
  return current.phase === 'PREPARING' && ['OPEN', 'AWAIT_RESULT', 'RESULT'].includes(props.game.phase)
})
const boardRows = computed(() => makeBoardRows(state.value?.categories ?? []))
// generation защищает от наложения запросов: ответ применяется, только если это
// ещё последний отправленный запрос; stopped — от применения после размонтирования.
let generation = 0
let timer: ReturnType<typeof setTimeout> | undefined
let stopped = false
// Поллинг поля — раз в 2 с: состояние «Своей игры» меняется редко (выбор вопроса,
// готовность), чаще не нужно; переходы фазы подхватываются немедленным refresh().
async function refresh() {
  const request = ++generation
  clearTimeout(timer)
  try {
    const result = props.host ? await api.request(apiEndpoints.sessions.jeopardy(props.sessionId)) : await api.request(apiEndpoints.lobby.jeopardy(props.sessionId), { headers: { 'X-Player-Token': props.token ?? '' } })
    if (stopped || request !== generation) return
    // Смена отвечающего обнуляет подтверждение оценки: оно относилось к прошлого игрока.
    const respondentChanged = state.value?.respondentId !== result.respondentId
    if (respondentChanged) confirmation.value = null
    state.value = result
    // Если раунд/фаза разошлись с тем, что видит родитель, — перечитываем и игровой
    // снимок, чтобы родительская панель не отставала от состояния поля.
    if (respondentChanged || result.roundId !== props.game.roundId || result.phase !== props.game.phase) {
      const game = props.host ? await api.request(apiEndpoints.sessions.game(props.sessionId)) : await api.request(apiEndpoints.lobby.game(props.sessionId), { headers: { 'X-Player-Token': props.token ?? '' } })
      if (stopped || request !== generation) return
      emit('updated', game)
    }
    error.value = ''
  } catch { if (!stopped && request === generation) error.value = 'Не удалось обновить игровое поле. Проверьте соединение.' }
  finally { if (!stopped && request === generation) timer = setTimeout(refresh, 2000) }
}
// Часы 250 мс — плавный отсчёт до закрытия готовности; при размонтировании
// гасим и таймер поллинга, и тик, и обесцениваем летящие ответы.
onMounted(() => { clock = setInterval(() => { now.value = Date.now() }, 250); void refresh() })
onBeforeUnmount(() => { stopped = true; generation++; clearTimeout(timer); clearInterval(clock) })
watch([() => props.game.roundId, () => props.game.phase], ([roundId, phase], [previousRound, previousPhase]) => {
  if (roundId !== previousRound) { readyPosition.value = null; confirmation.value = null; confirmClose.value = false; state.value = undefined; backgroundRefresh(); return }
  if (phase && phase !== previousPhase) backgroundRefresh()
})
// Ответ команды применяется мгновенно (applyPhase), а полное состояние поля
// подтягивается в фоне: нажатому элементу управления не нужно ждать лишний круг.
function applyPhase(phase: string | null | undefined) {
  if (phase && state.value) state.value = { ...state.value, phase }
}
function backgroundRefresh() {
  clearTimeout(timer)
  void refresh()
}
async function closeRound() {
  if (!state.value || busy.value || props.disconnected) return
  busy.value = true
  try { const game = await api.request(apiEndpoints.sessions.closeRound(props.sessionId), { body: { roundId: state.value.roundId } }); emit('updated', game); applyPhase(game.phase); confirmClose.value = false; backgroundRefresh() }
  catch (failure) { error.value = (failure as { data?: { message?: string } }).data?.message || 'Не удалось закрыть приём готовности.' }
  finally { busy.value = false }
}
async function select(questionId: string) {
  if (!state.value || busy.value || props.disconnected) return
  busy.value = true
  try { const body = { roundId: state.value.roundId, questionId }; const game = props.host ? await api.request(apiEndpoints.sessions.jeopardySelect(props.sessionId), { body }) : await api.request(apiEndpoints.lobby.jeopardySelect(props.sessionId), { body, headers: { 'X-Player-Token': props.token ?? '' } }); emit('updated', game); applyPhase(game.phase); backgroundRefresh() }
  catch (failure) { error.value = (failure as { data?: { message?: string } }).data?.message || 'Не удалось выбрать вопрос.' }
  finally { busy.value = false }
}
async function closeVote() {
  if (!state.value || busy.value || props.disconnected) return
  busy.value = true
  try { const game = await api.request(apiEndpoints.sessions.jeopardyCloseVote(props.sessionId), { body: { roundId: state.value.roundId } }); emit('updated', game); applyPhase(game.phase); backgroundRefresh() }
  catch (failure) { error.value = (failure as { data?: { message?: string } }).data?.message || 'Не удалось завершить голосование.' }
  finally { busy.value = false }
}
async function ready() {
  if (!state.value || busy.value || props.disconnected) return
  busy.value = true
  const roundId = state.value.roundId
  try { const receipt = await api.request(apiEndpoints.lobby.jeopardyReady(props.sessionId), { body: { roundId }, headers: { 'X-Player-Token': props.token ?? '' } }); if (props.game.roundId === roundId) readyPosition.value = receipt.position; backgroundRefresh() }
  catch (failure) { error.value = (failure as { data?: { message?: string } }).data?.message || 'Не удалось подтвердить готовность. Повторите.' }
  finally { busy.value = false }
}
async function next() {
  if (!state.value || busy.value || props.disconnected) return
  busy.value = true
  try { const game = await api.request(apiEndpoints.sessions.next(props.sessionId), { body: { roundId: state.value.roundId } }); emit('updated', game); applyPhase(game.phase); backgroundRefresh() }
  catch (failure) { error.value = (failure as { data?: { message?: string } }).data?.message || 'Не удалось перейти дальше.' }
  finally { busy.value = false }
}
async function judge() {
  if (!state.value || confirmation.value === null || busy.value || props.disconnected) return
  busy.value = true
  try { const game = await api.request(apiEndpoints.sessions.jeopardyJudge(props.sessionId), { body: { roundId: state.value.roundId, correct: confirmation.value, respondentId: state.value.respondentId } }); emit('updated', game); applyPhase(game.phase); confirmation.value = null; backgroundRefresh() }
  catch (failure) { error.value = (failure as { data?: { message?: string } }).data?.message || 'Не удалось сохранить оценку.' }
  finally { busy.value = false }
}
</script>

<template>
  <section class="retro-panel !p-3 max-sm:text-center sm:!p-6" aria-label="Своя игра">
    <div class="flex flex-wrap items-center justify-between gap-2 max-sm:justify-center">
      <h2 class="heading-display text-xl">{{ game.stageTitle }} · Своя игра</h2>
      <StatusBadge tone="terracotta">{{ state?.phase === 'BOARD' ? 'Поле' : state?.phase === 'RESULT' ? 'Итог вопроса' : state?.phase === 'PREPARING' ? 'Отсчёт' : 'Вопрос' }}</StatusBadge>
    </div>
    <p v-if="error" role="alert" class="mt-3 break-words rounded-control border-2 border-danger/40 bg-red-50 px-3 py-2 text-sm font-semibold text-danger">{{ error }}</p>
    <p v-if="!state" class="mt-3 flex items-center gap-2 text-muted" role="status"><span class="skeleton h-4 w-4 !rounded-full" /> Загружаем поле…</p>
    <template v-else>
      <div v-if="state.phase === 'BOARD'" class="mt-4 space-y-3">
        <p v-if="state.selectionMode === 'HOST'" class="text-sm font-semibold text-muted">{{ host ? 'Выберите вопрос на поле.' : 'Ведущий выбирает вопрос.' }}</p>
        <p v-else-if="state.selectionMode === 'ROUND_ROBIN'" class="flex flex-wrap items-center gap-2 text-sm font-semibold text-muted">
          <PlayerAvatar v-if="!state.canSelect && state.selectorName" :avatar="state.selectorAvatar" :name="state.selectorName" size="sm" highlight />
          <span>{{ state.canSelect ? 'Ваша очередь выбрать вопрос.' : state.selectorName ? `Вопрос выбирает ${state.selectorName}.` : 'Нет активных игроков для выбора вопроса.' }}</span>
        </p>
        <div v-else class="space-y-2">
          <p class="text-sm font-semibold text-muted">{{ state.myVote ? 'Ваш голос принят.' : host ? 'Игроки голосуют за вопрос.' : 'Выберите вопрос для голосования.' }} Голосов: {{ state.votes }} / {{ state.voters }}.</p>
          <button v-if="host" type="button" class="btn-secondary" :disabled="busy || disconnected || !state.votes" @click="closeVote">Завершить голосование</button>
        </div>
        <div class="overflow-x-auto rounded-control border-2 border-divider bg-surface p-2 sm:p-3" tabindex="0" aria-label="Игровое поле. При большом числе категорий прокрутите поле по горизонтали">
          <div
            class="grid w-full gap-1 pb-0.5 sm:gap-1.5 sm:pb-1"
            :style="{
              gridTemplateColumns: `minmax(2.25rem, 3.75rem) repeat(${state.categories.length}, minmax(0, 1fr))`,
              minWidth: state.categories.length > 5 ? `${state.categories.length * 4.5 + 3.25}rem` : undefined,
            }"
          >
            <div class="sticky left-0 z-10 flex min-h-14 items-center justify-center bg-surface px-1 font-display text-[10px] leading-tight text-muted sm:h-20 sm:text-sm">Баллы</div>
            <h3
              v-for="category in state.categories"
              :key="category.id"
              class="flex min-h-12 min-w-0 items-center justify-center overflow-hidden break-words rounded-control border-2 border-navy-700 bg-navy-600 p-1 text-center font-display text-[10px] font-normal leading-tight text-peach-100 hyphens-auto sm:h-20 sm:min-h-14 sm:p-2.5 sm:text-sm lg:text-base"
              :title="category.title"
            >{{ category.title }}</h3>
            <template v-for="row in boardRows" :key="`${row.points}-${row.index}`">
              <span class="sticky left-0 z-10 flex min-h-11 items-center justify-center bg-surface px-1 font-display text-xs font-bold tabular-nums text-brand-primary sm:min-h-14 sm:px-2 sm:text-base">{{ row.points }}</span>
              <template v-for="category in state.categories" :key="category.id">
                <button
                  v-if="boardQuestion(category, row)"
                  type="button"
                  class="min-h-11 min-w-0 rounded-control border-2 border-divider bg-peach-100 px-1 py-1.5 text-center font-display text-sm leading-none text-navy-700 shadow-retro-sm transition-all duration-150 hover:-translate-y-0.5 hover:border-brand-primary hover:bg-orange-100 hover:shadow-retro focus-visible:outline focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-focus disabled:cursor-not-allowed disabled:opacity-50 disabled:hover:translate-y-0 disabled:hover:shadow-retro-sm sm:min-h-14 sm:px-2 sm:py-2 sm:text-base lg:text-lg"
                  :disabled="!(host ? state.selectionMode === 'HOST' : state.canSelect) || boardQuestion(category, row)!.played || busy || disconnected"
                  :aria-label="`${category.title}, ${row.points} баллов${boardQuestion(category, row)!.played ? ', сыграно' : ''}`"
                  @click="select(boardQuestion(category, row)!.id)"
                >
                  <span aria-hidden="true">{{ boardQuestion(category, row)!.played ? '✓' : '?' }}</span>
                  <span v-if="boardQuestion(category, row)!.played" class="ml-1 hidden lg:inline">Сыграно</span>
                </button>
                <span v-else class="min-h-11 rounded-control border-2 border-dashed border-divider sm:min-h-14" aria-label="Вопрос отсутствует" />
              </template>
            </template>
          </div>
        </div>
      </div>
      <template v-else>
        <div class="mt-4 rounded-control border-2 border-divider bg-raised p-4 max-sm:text-center">
          <BlocksView v-if="matchingGame && Array.isArray(game.question)" :blocks="game.question as ContentBlock[]" emphasis />
          <p v-if="!matchingGame" class="text-muted" role="status">Обновляем вопрос…</p>
          <MediaImage v-if="matchingGame && state.phase === 'RESULT' && game.image" class="mt-3" :path="host ? `/api/sessions/${sessionId}/game/images/${game.image.id}` : `/api/lobby/${sessionId}/game/images/${game.image.id}`" :player-token="host ? undefined : token" alt="Изображение ответа" />
        </div>
        <p v-if="!host && state.respondentId && state.phase !== 'RESULT'" class="mt-3 text-sm font-semibold text-muted">Игрок отвечает устно. Ведущий оценит ответ.</p>
        <p v-if="game.phase === 'PREPARING' && matchingGame && opensIn > 0" class="mt-3 text-sm font-semibold text-teal-700" role="timer">Приготовьтесь: вопрос откроется примерно через {{ opensIn }} сек.</p>
        <p v-if="game.phase === 'OPEN' && matchingGame" class="mt-3 text-sm font-semibold text-teal-700" role="timer">До закрытия готовности примерно {{ closesIn }} сек.</p>
        <div v-if="state.respondentName" class="mt-3 flex flex-wrap items-center gap-2" role="status">
          <PlayerAvatar :avatar="state.respondentAvatar" :name="state.respondentName" size="md" highlight />
          <p class="text-lg font-bold">Отвечает: {{ state.respondentName }}</p>
        </div>
        <p v-if="readyPosition !== null" class="mt-3 rounded-control border-2 border-sage-400 bg-sage-50 px-3 py-2 text-sm font-bold text-sage-800" role="status">✓ Готовность принята. Ваша позиция: {{ readyPosition }}.</p>
        <button v-if="!host && state.phase === 'OPEN' && readyPosition === null" type="button" class="btn-primary mt-4 !min-h-14 !px-8 !text-lg" :disabled="busy || disconnected" @click="ready">Готов!</button>

        <div v-if="host && state.phase === 'OPEN'" class="mt-3">
          <button v-if="!confirmClose" type="button" class="btn-danger" :disabled="busy || disconnected" @click="confirmClose = true">Закрыть приём готовности</button>
          <div v-else class="rounded-control border-2 border-danger/40 bg-red-50 p-4" role="group" aria-label="Подтверждение закрытия приёма">
            <p class="text-sm font-semibold">Закрыть приём готовности? Игроки больше не смогут нажать «Готов» для этого вопроса.</p>
            <div class="mt-3 flex flex-wrap gap-2">
              <button type="button" class="btn-danger-solid" :disabled="busy || disconnected" @click="closeRound">{{ busy ? 'Закрываем…' : 'Закрыть приём' }}</button>
              <button type="button" class="btn-ghost" :disabled="busy" @click="confirmClose = false">Отмена</button>
            </div>
          </div>
        </div>

        <div v-if="host && ((state.respondentId && state.answerMode === 'MANUAL') || (!state.respondentId && state.phase === 'AWAIT_RESULT')) && state.phase !== 'RESULT'" class="mt-3">
          <p class="text-sm font-semibold">{{ state.respondentId ? 'Оцените ответ участника.' : 'Никто не нажал «Готов». Завершите вопрос.' }}</p>
          <div class="mt-2 flex flex-wrap gap-2">
            <button v-if="state.respondentId" type="button" class="btn-primary" :disabled="busy || disconnected" @click="confirmation = true">Ответ верный</button>
            <button type="button" class="btn-danger" :disabled="busy || disconnected" @click="confirmation = false">{{ state.respondentId ? 'Ответ неверный' : 'Завершить вопрос' }}</button>
          </div>
          <div v-if="confirmation !== null" class="mt-3 rounded-control border-2 border-divider bg-surface p-4">
            <p class="text-sm font-semibold">{{ state.respondentId ? `Зафиксировать оценку «${confirmation ? 'верно' : 'неверно'}»? Баллы будут изменены.` : 'Завершить вопрос без ответившего? Баллы не изменятся.' }}</p>
            <div class="mt-3 flex flex-wrap gap-2">
              <button type="button" class="btn-primary" :disabled="busy || disconnected" @click="judge">{{ busy ? 'Сохраняем…' : 'Подтвердить' }}</button>
              <button type="button" class="btn-ghost" :disabled="busy" @click="confirmation = null">Отмена</button>
            </div>
          </div>
        </div>

        <p v-if="state.phase === 'RESULT'" class="mt-3 rounded-control border-2 px-4 py-3 text-lg font-bold" :class="state.correct === false ? 'border-danger/40 bg-red-50 text-danger' : 'border-sage-400 bg-sage-50 text-sage-800'" role="status">{{ !state.respondentId ? 'Никто не ответил' : state.correct === null ? 'Вопрос завершён' : state.correct ? '✓ Ответ верный' : '✕ Ответ неверный' }}</p>
        <div v-if="host && state.phase === 'RESULT'" class="mt-4">
          <button type="button" class="btn-primary" :disabled="busy || disconnected" @click="next">Далее</button>
        </div>
        <BlocksView v-if="(host || state.phase === 'RESULT') && Array.isArray(state.answer)" :blocks="state.answer as ContentBlock[]" class="mt-3 rounded-control border-2 border-divider bg-surface p-4" />
      </template>
    </template>
  </section>
</template>
