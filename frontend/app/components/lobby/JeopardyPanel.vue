<script setup lang="ts">
import BlocksView from '~/components/content/BlocksView.vue'
import MediaImage from '~/components/content/MediaImage.vue'
import { boardRows as makeBoardRows, boardQuestion } from '~/utils/content/jeopardy-board.mjs'
import { useApi } from '~/composables/api/useApi'
import { apiEndpoints, type GameView, type JeopardyView } from '~/utils/apiEndpoints'
import type { ContentBlock } from '~/types/content/card'

const props = defineProps<{ sessionId: string; game: GameView; host?: boolean; token?: string; disconnected?: boolean }>()
const emit = defineEmits<{ updated: [game: GameView] }>()
const api = useApi()
const state = ref<JeopardyView>()
const error = ref('')
const busy = ref(false)
const readyPosition = ref<number | null>(null)
const confirmation = ref<boolean | null>(null)
const selectedAnswers = ref<number[]>([])
function toggleAnswer(position: number, checked: boolean) { selectedAnswers.value = checked ? [...selectedAnswers.value, position] : selectedAnswers.value.filter(value => value !== position) }
const confirmClose = ref(false)
const now = ref(Date.now())
const clockOffset = ref(0)
let clock: ReturnType<typeof setInterval> | undefined
watch(() => props.game.serverNow, value => { clockOffset.value = Date.parse(value) - Date.now() }, { immediate: true })
const opensIn = computed(() => props.game.opensAt ? Math.max(0, Math.ceil((Date.parse(props.game.opensAt) - now.value - clockOffset.value) / 1000)) : 0)
const closesIn = computed(() => props.game.deadline ? Math.max(0, Math.ceil((Date.parse(props.game.deadline) - now.value - clockOffset.value) / 1000)) : 0)
const matchingGame = computed(() => state.value?.roundId === props.game.roundId && state.value?.phase === props.game.phase)
const boardRows = computed(() => makeBoardRows(state.value?.categories ?? []))
let generation = 0
let timer: ReturnType<typeof setTimeout> | undefined
let stopped = false
async function refresh() {
  const request = ++generation
  clearTimeout(timer)
  try {
    const result = props.host ? await api.request(apiEndpoints.sessions.jeopardy(props.sessionId)) : await api.request(apiEndpoints.lobby.jeopardy(props.sessionId), { headers: { 'X-Player-Token': props.token ?? '' } })
    if (stopped || request !== generation) return
    const respondentChanged = state.value?.respondentId !== result.respondentId
    if (respondentChanged) confirmation.value = null
    state.value = result
    if (respondentChanged || result.roundId !== props.game.roundId || result.phase !== props.game.phase) {
      const game = props.host ? await api.request(apiEndpoints.sessions.game(props.sessionId)) : await api.request(apiEndpoints.lobby.game(props.sessionId), { headers: { 'X-Player-Token': props.token ?? '' } })
      if (stopped || request !== generation) return
      emit('updated', game)
    }
    error.value = ''
  } catch { if (!stopped && request === generation) error.value = 'Не удалось обновить игровое поле. Проверьте соединение.' }
  finally { if (!stopped && request === generation) timer = setTimeout(refresh, 2000) }
}
onMounted(() => { clock = setInterval(() => { now.value = Date.now() }, 250); void refresh() })
onBeforeUnmount(() => { stopped = true; generation++; clearTimeout(timer); clearInterval(clock) })
watch(() => props.game.roundId, () => { readyPosition.value = null; selectedAnswers.value = []; confirmation.value = null; confirmClose.value = false; state.value = undefined; void refresh() })
async function closeRound() {
  if (!state.value || busy.value || props.disconnected) return
  busy.value = true
  try { emit('updated', await api.request(apiEndpoints.sessions.closeRound(props.sessionId), { body: { roundId: state.value.roundId } })); confirmClose.value = false; await refresh() }
  catch (failure) { error.value = (failure as { data?: { message?: string } }).data?.message || 'Не удалось закрыть приём готовности.' }
  finally { busy.value = false }
}
async function select(questionId: string) {
  if (!state.value || busy.value || props.disconnected) return
  busy.value = true
  try { emit('updated', await api.request(apiEndpoints.sessions.jeopardySelect(props.sessionId), { body: { roundId: state.value.roundId, questionId } })); clearTimeout(timer); await refresh() }
  catch (failure) { error.value = (failure as { data?: { message?: string } }).data?.message || 'Не удалось выбрать вопрос.' }
  finally { busy.value = false }
}
async function ready() {
  if (!state.value || busy.value || props.disconnected) return
  busy.value = true
  const roundId = state.value.roundId
  try { const receipt = await api.request(apiEndpoints.lobby.jeopardyReady(props.sessionId), { body: { roundId }, headers: { 'X-Player-Token': props.token ?? '' } }); if (props.game.roundId === roundId) readyPosition.value = receipt.position; clearTimeout(timer); await refresh() }
  catch (failure) { error.value = (failure as { data?: { message?: string } }).data?.message || 'Не удалось подтвердить готовность. Повторите.' }
  finally { busy.value = false }
}
async function answer(option: number) {
  if (!state.value || busy.value || props.disconnected || !state.value.canAnswer) return
  busy.value = true
  try {
    emit('updated', await api.request(apiEndpoints.lobby.jeopardyAnswer(props.sessionId), { body: props.game.answerRule === 'ALL' ? { roundId: state.value.roundId, options: selectedAnswers.value } : { roundId: state.value.roundId, option }, headers: { 'X-Player-Token': props.token ?? '' } }))
    await refresh()
  } catch (failure) { error.value = (failure as { data?: { message?: string } }).data?.message || 'Не удалось сохранить ответ.' }
  finally { busy.value = false }
}
async function next() {
  if (!state.value || busy.value || props.disconnected) return
  busy.value = true
  try { emit('updated', await api.request(apiEndpoints.sessions.next(props.sessionId), { body: { roundId: state.value.roundId } })); clearTimeout(timer); await refresh() }
  catch (failure) { error.value = (failure as { data?: { message?: string } }).data?.message || 'Не удалось перейти дальше.' }
  finally { busy.value = false }
}
async function judge() {
  if (!state.value || confirmation.value === null || busy.value || props.disconnected) return
  busy.value = true
  try { emit('updated', await api.request(apiEndpoints.sessions.jeopardyJudge(props.sessionId), { body: { roundId: state.value.roundId, correct: confirmation.value, respondentId: state.value.respondentId } })); confirmation.value = null; clearTimeout(timer); await refresh() }
  catch (failure) { error.value = (failure as { data?: { message?: string } }).data?.message || 'Не удалось сохранить оценку.' }
  finally { busy.value = false }
}
</script>

<template>
  <section class="rounded-control bg-surface p-5" aria-label="Своя игра">
    <h2 class="text-xl font-semibold">{{ game.stageTitle }} · Своя игра</h2>
    <p v-if="error" role="alert" class="mt-2 text-danger">{{ error }}</p>
    <p v-if="!state" role="status" class="mt-3 text-muted">Загружаем поле…</p>
    <template v-else>
      <div v-if="state.phase === 'BOARD'" class="mt-3 space-y-3">
        <p>{{ host ? 'Выберите вопрос.' : 'Ведущий выбирает вопрос.' }}</p>
        <div class="overflow-x-auto" tabindex="0" aria-label="Игровое поле. Прокрутите для просмотра всех категорий">
          <div class="grid min-w-max gap-2 pb-2" :style="{ gridTemplateColumns: `5rem repeat(${state.categories.length}, minmax(9rem, 11rem))` }">
            <div class="flex h-20 items-center justify-center text-sm text-muted">Баллы</div>
            <h3 v-for="category in state.categories" :key="category.id" class="flex h-20 items-center justify-center overflow-y-auto break-words bg-raised p-3 text-center font-semibold">{{ category.title }}</h3>
            <template v-for="row in boardRows" :key="`${row.points}-${row.index}`">
              <span class="flex min-h-14 items-center justify-center border border-divider px-2 font-semibold">{{ row.points }}</span>
              <template v-for="category in state.categories" :key="category.id">
                <button v-if="boardQuestion(category, row)" type="button" class="min-h-14 rounded-control border border-divider bg-canvas px-3 py-2 text-center text-lg font-semibold text-link focus-visible:outline focus-visible:outline-2 focus-visible:outline-focus disabled:cursor-not-allowed disabled:opacity-50" :disabled="!host || boardQuestion(category, row)!.played || busy || disconnected" :aria-label="`${category.title}, ${row.points} баллов${boardQuestion(category, row)!.played ? ', сыграно' : ''}`" @click="select(boardQuestion(category, row)!.id)">{{ boardQuestion(category, row)!.played ? '✓ Сыграно' : '?' }}</button>
                <span v-else class="min-h-14" aria-label="Вопрос отсутствует" />
              </template>
            </template>
          </div>
        </div>
      </div>
      <template v-else>
        <BlocksView v-if="matchingGame && Array.isArray(game.question)" :blocks="game.question as ContentBlock[]" emphasis class="mt-3" />
        <ul v-if="matchingGame && game.options.length" class="mt-3 space-y-2" aria-label="Варианты ответа"><li v-for="option in game.options" :key="option.position" class="rounded-control bg-raised p-3 break-words"><span>{{ option.text }} <span v-if="(host || state.phase === 'RESULT') && (state.correctOptions?.includes(option.position) || state.correctOption === option.position)" class="text-link">✓ Правильный вариант</span></span><UCheckbox v-if="!host && state.canAnswer && game.answerRule === 'ALL'" :model-value="selectedAnswers.includes(option.position)" :aria-label="`Выбрать ${option.text}`" @update:model-value="toggleAnswer(option.position, $event)" /><button v-if="!host && state.canAnswer && game.answerRule !== 'ALL'" type="button" class="ml-3 min-h-11 rounded-control bg-brand-primary px-4 disabled:opacity-50" :disabled="busy || disconnected" @click="answer(option.position)">Ответить</button></li></ul>
        <UButton v-if="!host && state.canAnswer && game.answerRule === 'ALL'" class="mt-3" :disabled="busy || disconnected || !selectedAnswers.length" @click="answer(0)">Ответить</UButton>
        <p v-if="!matchingGame" class="mt-3 text-muted" role="status">Обновляем вопрос…</p>
        <div v-if="host && state.phase === 'OPEN'" class="mt-3">
          <button v-if="!confirmClose" type="button" class="min-h-11 text-link underline" :disabled="busy || disconnected" @click="confirmClose = true">Закрыть приём готовности</button>
          <div v-else class="rounded-control border border-divider p-3" role="group" aria-label="Подтверждение закрытия приёма"><p>Закрыть приём готовности? Игроки больше не смогут нажать «Готов» для этого вопроса.</p><button type="button" class="mr-3 min-h-11 underline" :disabled="busy || disconnected" @click="closeRound">Закрыть приём</button><button type="button" class="min-h-11 underline" :disabled="busy" @click="confirmClose = false">Отмена</button></div>
        </div>
        <p v-if="state.phase === 'PREPARING' && matchingGame" class="mt-3 text-muted" role="timer">Приготовьтесь: вопрос откроется примерно через {{ opensIn }} сек.</p>
        <p v-if="state.phase === 'OPEN' && matchingGame" class="mt-3 text-muted" role="timer">До закрытия готовности примерно {{ closesIn }} сек.</p>
        <p v-if="state.respondentName" class="mt-3" role="status">Отвечает: {{ state.respondentName }}</p>
        <p v-if="readyPosition !== null" class="mt-3" role="status">Готовность принята. Позиция: {{ readyPosition }}.</p>
        <button v-if="!host && state.phase === 'OPEN' && readyPosition === null" type="button" class="mt-3 min-h-11 rounded-control bg-brand-primary px-4 disabled:opacity-50" :disabled="busy || disconnected" @click="ready">Готов</button>
        <div v-if="host && ((state.respondentId && state.answerMode === 'MANUAL') || (!state.respondentId && state.phase === 'AWAIT_RESULT')) && state.phase !== 'RESULT'" class="mt-3">
          <p>{{ state.respondentId ? 'Оцените ответ участника.' : 'Никто не нажал «Готов». Завершите вопрос.' }}</p>
          <button v-if="state.respondentId" type="button" class="mr-3 min-h-11 text-link underline" :disabled="busy || disconnected" @click="confirmation = true">Ответ верный</button><button type="button" class="min-h-11 text-danger underline" :disabled="busy || disconnected" @click="confirmation = false">{{ state.respondentId ? 'Ответ неверный' : 'Завершить вопрос' }}</button>
          <div v-if="confirmation !== null" class="rounded-control border border-divider p-3"><p>{{ state.respondentId ? `Зафиксировать оценку «${confirmation ? 'верно' : 'неверно'}»? Баллы будут изменены.` : 'Завершить вопрос без ответившего? Баллы не изменятся.' }}</p><button type="button" class="mr-3 min-h-11 underline" :disabled="busy || disconnected" @click="judge">Подтвердить</button><button type="button" class="min-h-11 underline" @click="confirmation = null">Отмена</button></div>
        </div>
        <p v-if="state.phase === 'RESULT'" class="mt-3" role="status">{{ !state.respondentId ? 'Никто не ответил' : state.correct === null ? 'Вопрос завершён' : state.correct ? '✓ Ответ верный' : '✕ Ответ неверный' }}</p>
        <MediaImage v-if="matchingGame && state.phase === 'RESULT' && game.image" :path="host ? `/api/sessions/${sessionId}/game/images/${game.image.id}` : `/api/lobby/${sessionId}/game/images/${game.image.id}`" :player-token="host ? undefined : token" alt="Изображение ответа" />
        <button v-if="host && state.phase === 'RESULT'" type="button" class="mt-4 min-h-11 rounded-control bg-brand-primary px-4 disabled:opacity-50" :disabled="busy || disconnected" @click="next">Далее</button>
        <BlocksView v-if="(host || state.phase === 'RESULT') && Array.isArray(state.answer)" :blocks="state.answer as ContentBlock[]" class="mt-3" />
      </template>
    </template>
  </section>
</template>
