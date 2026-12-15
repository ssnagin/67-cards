<script setup lang="ts">
import { useApi } from '~/composables/api/useApi'
import { apiEndpoints } from '~/utils/apiEndpoints'
const props = defineProps<{ sessionId: string }>()
const api = useApi()
const seconds = ref<number | null>(null)
const delay = ref(10)
const savedDelay = ref(10)
const loading = ref(true)
const error = ref('')
async function load() {
  loading.value = true
  try { const result = await api.request(apiEndpoints.sessions.autoAdvance(props.sessionId)); seconds.value = result.seconds; delay.value = result.delay ?? result.seconds ?? 10; savedDelay.value = delay.value }
  catch { error.value = 'Не удалось загрузить настройку перехода.' }
  finally { loading.value = false }
}
async function save(value: number | null) {
  if (!Number.isInteger(delay.value) || delay.value < 3 || delay.value > 120) { error.value = 'Укажите задержку от 3 до 120 секунд.'; return }
  loading.value = true
  error.value = ''
  try { const result = await api.request(apiEndpoints.sessions.setAutoAdvance(props.sessionId), { body: { seconds: value, delay: delay.value } }); seconds.value = result.seconds; savedDelay.value = result.delay }
  catch { error.value = 'Не удалось сохранить настройку. Повторите попытку.' }
  finally { loading.value = false }
}
onMounted(load)
</script>
<template>
  <section class="my-4 rounded-control border border-divider bg-surface p-4" aria-label="Автоматический переход">
    <label class="flex min-h-11 items-center gap-2"><input type="checkbox" :checked="seconds !== null" :disabled="loading" @change="save(($event.target as HTMLInputElement).checked ? delay : null)"> Автоматически переходить после ответа</label>
    <div class="flex flex-wrap items-center gap-3">
      <label>Задержка, сек. <input v-model.number="delay" type="number" min="3" max="120" class="min-h-11 w-20 border border-divider bg-canvas px-2"></label>
      <button type="button" class="min-h-11 text-link underline disabled:opacity-50" :disabled="loading || delay === savedDelay" @click="save(seconds === null ? null : delay)">Применить</button>
    </div>
    <p class="text-sm text-muted">Переход можно остановить, сняв отметку. Результат рынка ведущий выбирает вручную.</p>
    <p v-if="error" role="alert" class="text-danger">{{ error }}</p>
  </section>
</template>
