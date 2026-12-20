<script setup lang="ts">
import AppIcon from '~/components/base/AppIcon.vue'
import NumberInput from '~/components/ui/NumberInput.vue'
import type { DynamicBalance } from '~/types/content/game'

// Общие настройки сценария: изменяемые модели принадлежат странице редактора,
// поэтому автосохранение и проверка ограничений остаются в родителе.
defineProps<{ pending: boolean; dirty: boolean }>()
const emit = defineEmits<{ close: []; reset: []; save: [] }>()
const initialBalance = defineModel<number>('initialBalance', { required: true })
const transitionEnabled = defineModel<boolean>('transitionEnabled', { required: true })
const transitionDelay = defineModel<number>('transitionDelay', { required: true })
const dynamicBalance = defineModel<DynamicBalance>('dynamicBalance', { required: true })

const dynamicDetails = ref<HTMLDetailsElement | null>(null)
onMounted(() => {
  if (dynamicBalance.value.enabled || dynamicBalance.value.reductionEnabled) {
    if (dynamicDetails.value) dynamicDetails.value.open = true
  }
})
</script>

<template>
  <form class="space-y-4" @submit.prevent="emit('save')">
    <div class="flex items-start justify-between gap-3">
      <h2 class="heading-display text-xl">Общие настройки</h2>
      <button type="button" class="icon-btn" aria-label="Закрыть общие настройки" title="Закрыть" @click="emit('close')">
        <AppIcon name="xmark" :size="16" />
      </button>
    </div>

    <div class="grid gap-4 sm:grid-cols-2">
      <section class="rounded-control border-2 border-divider bg-canvas p-4">
        <h3 class="text-sm font-bold">Старт</h3>
        <label class="mt-3 block text-sm font-semibold">Начальный баланс игрока
          <NumberInput v-model.number="initialBalance" class="settings-input" min="0" max="1000000" :disabled="pending" required />
        </label>
        <p class="mt-1.5 text-sm text-muted">Сколько баллов получает каждый игрок при старте. Можно оставить 0.</p>
      </section>

      <section class="rounded-control border-2 border-divider bg-canvas p-4">
        <h3 class="text-sm font-bold">Переходы</h3>
        <label class="mt-3 flex min-h-11 items-center gap-2 text-sm font-semibold">
          <UCheckbox v-model="transitionEnabled" :disabled="pending" /> Переходить после результата
        </label>
        <label class="mt-2 block text-sm font-semibold">Задержка показа, сек.
          <NumberInput v-model.number="transitionDelay" class="settings-input" min="3" max="120" :disabled="pending" required />
        </label>
        <p class="mt-1.5 text-sm text-muted">Задержку можно менять в лобби и во время игры.</p>
      </section>
    </div>

    <details ref="dynamicDetails" class="rounded-control border-2 border-divider bg-canvas">
      <summary class="flex min-h-11 cursor-pointer items-center justify-between gap-3 px-4 py-2.5 text-sm font-bold">
        Динамический баланс
        <span class="text-xs font-normal text-muted">{{ dynamicBalance.enabled || dynamicBalance.reductionEnabled ? 'включён' : 'выключен' }}</span>
      </summary>
      <fieldset class="space-y-4 border-t-2 border-divider p-4" :disabled="pending">
        <div>
          <label class="flex min-h-11 items-center gap-2 text-sm font-semibold">
            <UCheckbox v-model="dynamicBalance.enabled" /> Модификаторы награды по месту
          </label>
          <template v-if="dynamicBalance.enabled">
            <p class="mt-1 text-sm text-muted">Проценты применяются только к положительной награде. Места определяются до начала раунда.</p>
            <div class="mt-3 grid gap-4 sm:grid-cols-2">
              <div class="space-y-2">
                <p class="text-xs font-bold uppercase tracking-wider text-terracotta-700">Штрафы лидерам</p>
                <label v-for="(_, index) in dynamicBalance.leaderPenalties" :key="`leader-${index}`" class="block text-sm font-semibold">
                  {{ index + 1 }} место, %
                  <NumberInput v-model.number="dynamicBalance.leaderPenalties[index]" min="0" max="100" required class="settings-input" />
                </label>
              </div>
              <div class="space-y-2">
                <p class="text-xs font-bold uppercase tracking-wider text-sage-700">Бонусы отстающим</p>
                <label v-for="(_, index) in dynamicBalance.trailingBonuses" :key="`trailing-${index}`" class="block text-sm font-semibold">
                  {{ index + 1 }} с конца, %
                  <NumberInput v-model.number="dynamicBalance.trailingBonuses[index]" min="0" max="100" required class="settings-input" />
                </label>
              </div>
            </div>
          </template>
        </div>

        <div class="border-t-2 border-dashed border-divider pt-3">
          <label class="flex min-h-11 items-center gap-2 text-sm font-semibold">
            <UCheckbox v-model="dynamicBalance.reductionEnabled" /> Кубик лидеру при большом отрыве
          </label>
          <template v-if="dynamicBalance.reductionEnabled">
            <div class="mt-2 grid gap-3 sm:grid-cols-2">
              <label class="block text-sm font-semibold">Порог отрыва от второго места, %
                <NumberInput :model-value="dynamicBalance.leadThresholdPercent ?? 0" min="0" max="1000000000" required class="settings-input" @update:model-value="dynamicBalance.leadThresholdPercent = $event === '' ? null : Number($event)" />
              </label>
              <label class="block text-sm font-semibold">Граней для уменьшения баланса вдвое
                <NumberInput v-model.number="dynamicBalance.reductionFaces" min="1" max="6" required class="settings-input" />
              </label>
            </div>
            <p class="mt-2 text-sm text-muted">Отрыв считается от положительного баланса второго игрока. При ничьей или неположительном балансе второго места бросок не делается.</p>
          </template>
        </div>
      </fieldset>
    </details>

    <div class="flex flex-wrap items-center gap-3">
      <button v-if="dirty" type="button" class="btn-ghost" :disabled="pending" @click="emit('reset')">Отменить изменения</button>
      <p class="text-sm font-semibold text-muted" role="status">{{ dirty ? 'Ожидаем сохранения изменений…' : 'Настройки сохранены.' }}</p>
    </div>
  </form>
</template>
