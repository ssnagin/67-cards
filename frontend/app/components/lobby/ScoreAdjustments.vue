<script setup lang="ts">
import PlayerAvatar from '~/components/ui/PlayerAvatar.vue'
import NumberInput from '~/components/ui/NumberInput.vue'
import { useApi } from '~/composables/api/useApi'
import { apiEndpoints, type GameView, type ScoreAdjustment } from '~/utils/apiEndpoints'

const props = defineProps<{ sessionId: string; game: GameView; disconnected?: boolean }>()
const emit = defineEmits<{ updated: [game: GameView] }>()
const api = useApi()
const busy = defineModel<boolean>('busy', { required: true })
const adjustmentError = ref('')
const adjustmentNotice = ref('')
const adjustmentPlayer = ref('')
const adjustmentAmount = ref<number | null>(null)
const adjustmentReason = ref('')
const pendingAdjustment = ref<{ commandId: string; playerId: string; amount: number; reason: string } | null>(null)
const confirmingAdjustment = ref(false)
const adjustmentUncertain = ref(false)
const adjustments = ref<ScoreAdjustment[]>([])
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
    // Команда могла дойти до сервера, но ответ потерялся (таймаут/ошибка) —
    // сохраняем ту же команду для точного повтора, чтобы не задвоить списание.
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

// Поддержка восстановления после перезагрузки
onMounted(() => {
  try {
    const saved = sessionStorage.getItem(pendingKey)
    if (saved) {
      pendingAdjustment.value = JSON.parse(saved)
      confirmingAdjustment.value = true
      adjustmentUncertain.value = true
      adjustmentError.value = 'Предыдущий запрос не подтверждён. Повторите его, чтобы узнать результат.'
    }
  } catch { sessionStorage.removeItem(pendingKey) }
  void loadAdjustments()
})
</script>

<template>
  <section class="retro-panel" aria-label="Корректировка баллов">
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
</template>
