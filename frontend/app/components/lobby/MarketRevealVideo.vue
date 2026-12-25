<script setup lang="ts">
// Видео раскрытия исхода рынка: эндпоинт требует Authorization-заголовок, который <video src>
// отправить не может, потому видео скачивается как blob и играется из object URL.
// generation + AbortController отбрасывают ответ, вернувшийся после смены раунда/видео.
import { apiEndpoints, type GameView } from '~/utils/apiEndpoints'
import { useApi } from '~/composables/api/useApi'
import { useAuthSession } from '~/composables/auth/useAuthSession'

const props = defineProps<{ sessionId: string; roundId: string; videoId: string }>()
const emit = defineEmits<{ completed: [game: GameView] }>()
const config = useRuntimeConfig()
const session = useAuthSession()
const api = useApi()
const player = ref<HTMLVideoElement>()
const source = ref('')
const error = ref('')
const ended = ref(false)
const completing = ref(false)
let abort: AbortController | undefined
let generation = 0

/** Загрузка видео: прерывает предыдущую попытку (abort), освобождает старый object URL,
 *  затем качает новое видео и проигрывает его; autoplay может быть заблокирован браузером —
 *  тогда предлагаем нажать воспроизведение вручную. */
async function load() {
  const current = ++generation
  abort?.abort(); abort = new AbortController()
  if (source.value) URL.revokeObjectURL(source.value)
  source.value = ''; error.value = ''; ended.value = false
  const headers = new Headers()
  const token = await session.ensureFreshToken()
  if (token) headers.set('Authorization', token)
  try {
    const response = await fetch(`${config.public.apiBase}/api/sessions/${props.sessionId}/game/market/videos/${props.videoId}`, { headers, signal: abort.signal })
    if (!response.ok) throw new Error('Не удалось загрузить видео. Повторите или попросите ведущего раскрыть исход без видео.')
    const blob = await response.blob()
    if (current !== generation) return
    source.value = URL.createObjectURL(blob)
    await nextTick()
    try { await player.value?.play() } catch { error.value = 'Нажмите воспроизведение, чтобы показать видео.' }
  } catch (failure) { if (current === generation) error.value = failure instanceof Error ? failure.message : 'Не удалось загрузить видео.' }
}
/** По окончании видео сообщает серверу завершить раунд; completing защищает от повторного вызова
 *  (событие ended может прийти дважды). */
async function finish() {
  if (completing.value) return
  ended.value = true; completing.value = true; error.value = ''
  try { emit('completed', await api.request(apiEndpoints.sessions.finishMarketVideo(props.sessionId), { body: { roundId: props.roundId } })) }
  catch { error.value = 'Не удалось раскрыть результат. Повторите попытку или попросите ведущего раскрыть исход без видео.' }
  finally { completing.value = false }
}
watch(() => [props.roundId, props.videoId], () => { void load() }, { immediate: true })
onBeforeUnmount(() => { generation++; abort?.abort(); if (source.value) URL.revokeObjectURL(source.value) })
</script>

<template>
  <section class="retro-panel text-center" aria-label="Видео раскрытия исхода">
    <h2 class="heading-display text-2xl">Смотрим результат</h2>
    <video v-if="source" ref="player" :src="source" controls playsinline class="mx-auto mt-3 max-h-[540px] w-full max-w-4xl rounded-control bg-black" @ended="finish" />
    <p v-else-if="!error" class="mt-4 text-xl text-muted" role="status">Загружаем видео…</p>
    <p v-if="error" class="mt-4 text-lg text-danger" role="alert">{{ error }}</p>
    <button v-if="error && !source" type="button" class="btn-secondary mt-3" @click="load">Повторить загрузку</button>
    <button v-if="ended && error" type="button" class="btn-primary mt-3" :disabled="completing" @click="finish">Повторить раскрытие результата</button>
    <p v-if="completing" class="mt-3 text-xl" role="status">Раскрываем результат…</p>
  </section>
</template>
