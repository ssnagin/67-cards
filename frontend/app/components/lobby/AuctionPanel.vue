<script setup lang="ts">
import { useApi } from '~/composables/api/useApi'
import { apiEndpoints, type AuctionView } from '~/utils/apiEndpoints'

const props = defineProps<{ sessionId: string; host?: boolean; token?: string; disconnected?: boolean; balance?: number | null }>()
const api = useApi()
const auction = ref<AuctionView>()
const amount = ref<number>()
const pending = ref(false)
const confirmClose = ref(false)
const error = ref('')
const notice = ref('')
let timer: ReturnType<typeof setTimeout> | undefined
let stopped = false
let attempt: { roundId: string; commandId: string; amount: number } | undefined
async function refresh() {
  try {
    auction.value = props.host ? await api.request(apiEndpoints.sessions.auction(props.sessionId)) : await api.request(apiEndpoints.lobby.auction(props.sessionId), { headers: { 'X-Player-Token': props.token ?? '' } })
  } catch { if (!stopped) error.value = 'Не удалось обновить торги. Повторяем подключение.' }
  finally { if (!stopped) timer = setTimeout(refresh, 2000) }
}
onMounted(refresh)
onBeforeUnmount(() => { stopped = true; clearTimeout(timer) })
async function bid() {
  if (!auction.value || pending.value || !Number.isInteger(amount.value)) return
  attempt ??= { roundId: auction.value.roundId, commandId: crypto.randomUUID(), amount: amount.value! }
  pending.value = true; error.value = ''; notice.value = ''
  try {
    auction.value = await api.request(apiEndpoints.lobby.auctionBid(props.sessionId), { body: attempt, headers: { 'X-Player-Token': props.token ?? '' } })
    attempt = undefined; notice.value = 'Ставка принята.'
  } catch (failure) { error.value = (failure as { data?: { message?: string } }).data?.message || 'Не удалось подтвердить ставку. Повторите запрос.' }
  finally { pending.value = false }
}
async function close() {
  if (!auction.value || pending.value) return
  pending.value = true; error.value = ''
  try { auction.value = await api.request(apiEndpoints.sessions.auctionClose(props.sessionId), { body: { roundId: auction.value.roundId } }); confirmClose.value = false }
  catch (failure) { error.value = (failure as { data?: { message?: string } }).data?.message || 'Не удалось закрыть торги.' }
  finally { pending.value = false }
}
</script>

<template>
  <section class="rounded-control bg-surface p-5" aria-label="Аукцион">
    <h2 class="text-xl font-semibold">Аукцион</h2>
    <p v-if="error" role="alert" class="mt-3 text-danger">{{ error }}</p>
    <p v-if="notice" role="status" class="mt-3">{{ notice }}</p>
    <p v-if="!auction" role="status">Загружаем лот…</p>
    <template v-else>
      <h3 class="mt-3 break-words text-lg font-semibold">{{ auction.lot.title }}</h3>
      <p class="mt-2 whitespace-pre-wrap break-words">{{ auction.lot.description }}</p>
      <p class="mt-2">Награда: {{ auction.lot.reward }}</p>
      <p>Текущая ставка: {{ auction.currentBid ?? 'пока нет' }}</p>
      <p>Следующая минимальная ставка: {{ auction.minimumBid }}</p>
      <p v-if="auction.leaderName">Лидирует: {{ auction.leaderName }}</p>
      <p v-if="balance != null">Ваш баланс: {{ balance }}</p>
      <p v-if="auction.phase === 'RESULT'" role="status">{{ auction.winnerName ? `Победитель: ${auction.winnerName}` : 'Ставок не было' }}</p>
      <form v-if="!host && auction.phase === 'OPEN'" class="mt-3" @submit.prevent="bid">
        <label>Сумма ставки <input v-model.number="amount" type="number" :min="auction.minimumBid" required class="min-h-11 w-full rounded-control border border-divider bg-canvas px-3"></label>
        <button type="submit" :disabled="pending || disconnected" class="mt-2 min-h-11 rounded-control bg-brand-primary px-4 disabled:opacity-50">{{ pending ? 'Отправляем…' : 'Сделать ставку' }}</button>
      </form>
      <div v-if="host && auction.phase === 'OPEN'" class="mt-3">
        <button v-if="!confirmClose" type="button" class="min-h-11 text-danger underline" @click="confirmClose = true">Завершить торги</button>
        <div v-else role="group" aria-label="Подтверждение завершения торгов"><p>Завершить торги по этому лоту? Победитель оплатит ставку. Отменить результат нельзя.</p><button type="button" class="mr-4 min-h-11 text-danger underline" :disabled="pending || disconnected" @click="close">Завершить</button><button type="button" class="min-h-11 underline" @click="confirmClose = false">Отмена</button></div>
      </div>
    </template>
  </section>
</template>
