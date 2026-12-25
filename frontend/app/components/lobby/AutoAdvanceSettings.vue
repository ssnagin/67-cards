<script setup lang="ts">
// Настройка автоматического перехода к следующему раунду (только для ведущего):
// seconds === null означает «переход ручной»; delay — задержка перед автопереходом (3–120 с).
// savedDelay нужен, чтобы кнопка «Применить» была активна лишь при реальном изменении.
import AppIcon from '~/components/base/AppIcon.vue'
import NumberInput from '~/components/ui/NumberInput.vue'
import InlineAlert from '~/components/ui/InlineAlert.vue'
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
  <section
    class="retro-panel"
    aria-label="Автоматический переход"
    :aria-busy="loading"
  >
    <div class="flex flex-wrap items-center justify-between gap-3">
      <div class="flex min-w-0 items-center gap-3">
        <span
          class="grid h-11 w-11 shrink-0 place-items-center rounded-control border-2 border-divider bg-raised text-teal-700 shadow-retro-sm"
          aria-hidden="true"
        >
          <AppIcon name="clock" :size="20" />
        </span>
        <div class="min-w-0">
          <p class="eyebrow">Настройка раунда</p>
          <h2 class="heading-display text-xl leading-tight">Автоматический переход</h2>
        </div>
      </div>
      <span v-if="loading" class="text-xs font-semibold text-muted" role="status">Обновляем…</span>
    </div>

    <div class="mt-4 space-y-3">
      <label
        class="flex min-h-11 cursor-pointer items-center gap-3 rounded-control border-2 border-divider bg-canvas px-3.5 py-2.5 text-[15px] font-semibold leading-5 text-content transition-colors duration-150 hover:border-navy-300 focus-within:border-teal-500"
        :class="loading ? 'cursor-not-allowed opacity-60' : ''"
      >
        <input
          type="checkbox"
          class="h-5 w-5 shrink-0 accent-teal-600"
          :checked="seconds !== null"
          :disabled="loading"
          @change="save(($event.target as HTMLInputElement).checked ? delay : null)"
        >
        <span>Автоматически переходить после ответа</span>
      </label>

      <div class="flex flex-wrap items-end gap-3">
        <label class="flex flex-col gap-1.5 text-sm font-semibold text-content">
          <span>Задержка, сек.</span>
          <NumberInput
            v-model.number="delay"
            class="!w-24"
            :min="3"
            :max="120"
            :disabled="loading"
          />
        </label>
        <button
          type="button"
          class="btn-secondary"
          :disabled="loading || delay === savedDelay"
          @click="save(seconds === null ? null : delay)"
        >
          <AppIcon name="check" :size="15" />
          Применить
        </button>
      </div>
    </div>

    <p class="mt-3 text-sm leading-6 text-muted">
      Переход можно остановить, сняв отметку. Результат рынка ведущий выбирает вручную.
    </p>
    <InlineAlert v-if="error" tone="error" class="mt-3" title="Ошибка настройки перехода">
      {{ error }}
    </InlineAlert>
  </section>
</template>
