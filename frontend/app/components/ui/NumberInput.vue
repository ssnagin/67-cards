<script setup lang="ts">
import AppIcon from '~/components/base/AppIcon.vue'

// Числовое поле в ретро-стиле: единая рамка вместо вложенного белого input
// и аккуратные кнопки-стрелки вместо нативных спиннеров браузера.
const props = withDefaults(defineProps<{
  modelValue?: string | number | null
  min?: number | string
  max?: number | string
  step?: number | string
  disabled?: boolean
  required?: boolean
  id?: string
  name?: string
  placeholder?: string
  invalid?: boolean
  describedBy?: string
}>(), { modelValue: null, min: undefined, max: undefined, step: 1, id: undefined, name: undefined, placeholder: undefined, invalid: false, describedBy: undefined })

const emit = defineEmits<{ 'update:modelValue': [value: string | number] }>()

const numericValue = computed(() => {
  if (props.modelValue === '' || props.modelValue === null || props.modelValue === undefined) return null
  const value = Number(props.modelValue)
  return Number.isFinite(value) ? value : null
})

const minValue = computed(() => {
  const value = Number(props.min)
  return props.min !== undefined && props.min !== '' && Number.isFinite(value) ? value : -Infinity
})

const maxValue = computed(() => {
  const value = Number(props.max)
  return props.max !== undefined && props.max !== '' && Number.isFinite(value) ? value : Infinity
})

const stepValue = computed(() => {
  const value = Number(props.step)
  return Number.isFinite(value) && value > 0 ? value : 1
})

const atMin = computed(() => numericValue.value !== null && numericValue.value <= minValue.value)
const atMax = computed(() => numericValue.value !== null && numericValue.value >= maxValue.value)

function onInput(event: Event) {
  const raw = (event.target as HTMLInputElement).value
  if (raw === '') { emit('update:modelValue', ''); return }
  const value = Number(raw)
  emit('update:modelValue', Number.isNaN(value) ? raw : value)
}

function adjust(direction: 1 | -1) {
  if (props.disabled) return
  const base = numericValue.value ?? (Number.isFinite(minValue.value) ? minValue.value : 0)
  let next = base + stepValue.value * direction
  if (next < minValue.value) next = minValue.value
  if (next > maxValue.value) next = maxValue.value
  // Убираем хвосты плавающей точки для шагов вроде 0.01.
  next = Math.round(next * 1e6) / 1e6
  emit('update:modelValue', next)
}
</script>

<template>
  <div class="number-input settings-input" :class="{ 'is-disabled': disabled, 'is-invalid': invalid }">
    <input
      :id="id"
      :name="name"
      type="number"
      class="number-input__control"
      :value="modelValue ?? ''"
      :min="min"
      :max="max"
      :step="step"
      :placeholder="placeholder"
      :required="required"
      :disabled="disabled"
      :aria-invalid="invalid ? 'true' : undefined"
      :aria-describedby="describedBy"
      @input="onInput"
    >
    <span class="number-stepper" aria-hidden="false">
      <button
        type="button"
        class="number-step"
        tabindex="-1"
        aria-label="Увеличить значение"
        :disabled="disabled || atMax"
        @mousedown.prevent
        @click="adjust(1)"
      >
        <AppIcon name="chevron-up" :size="11" />
      </button>
      <button
        type="button"
        class="number-step"
        tabindex="-1"
        aria-label="Уменьшить значение"
        :disabled="disabled || atMin"
        @mousedown.prevent
        @click="adjust(-1)"
      >
        <AppIcon name="chevron-down" :size="11" />
      </button>
    </span>
  </div>
</template>

<style scoped>
.number-input {
  display: flex;
  min-height: 2.75rem;
  width: 100%;
  align-items: stretch;
  overflow: hidden;
  border-radius: var(--radius-control, 0.75rem);
  border: 2px solid var(--color-divider);
  background: var(--color-surface);
  transition: border-color 150ms ease, box-shadow 150ms ease;
}

.number-input:focus-within {
  border-color: #338E9B;
  box-shadow: 0 0 0 2px rgba(51, 142, 155, 0.35);
}

.number-input.is-disabled {
  cursor: not-allowed;
  opacity: 0.6;
}

.number-input.is-invalid {
  border-color: var(--color-danger);
}

.number-input.is-invalid:focus-within {
  border-color: var(--color-danger);
  box-shadow: 0 0 0 2px rgba(179, 38, 30, 0.28);
}

.number-input__control {
  min-width: 0;
  flex: 1 1 auto;
  border: 0;
  background: transparent;
  padding: 0.5rem 0 0.5rem 0.875rem;
  font-size: 15px;
  line-height: 1.25rem;
  color: var(--color-text);
  outline: none;
  box-shadow: none;
  appearance: textfield;
  -moz-appearance: textfield;
}

.number-input__control::-webkit-outer-spin-button,
.number-input__control::-webkit-inner-spin-button {
  margin: 0;
  -webkit-appearance: none;
}

.number-input__control::placeholder {
  color: var(--color-muted);
}

.number-input__control:disabled {
  cursor: not-allowed;
}

.number-stepper {
  display: flex;
  width: 1.75rem;
  flex: 0 0 1.75rem;
  flex-direction: column;
  align-self: center;
  height: 2rem;
  margin-right: 0.25rem;
  overflow: hidden;
  border: 1px solid var(--color-divider);
  border-radius: 0.375rem;
  background: var(--color-raised);
}

.number-step {
  display: flex;
  min-height: 0;
  flex: 1 1 0;
  align-items: center;
  justify-content: center;
  color: var(--color-muted);
  transition: background-color 120ms ease, color 120ms ease;
}

.number-step + .number-step {
  border-top: 1px solid var(--color-divider);
}

.number-step:hover:not(:disabled) {
  background: #1C4D71;
  color: #FEF1DE;
}

.number-step:active:not(:disabled) {
  background: #163D5B;
}

.number-step:focus-visible {
  outline: 2px solid var(--color-focus);
  outline-offset: -2px;
}

.number-step:disabled {
  cursor: not-allowed;
  opacity: 0.35;
}
</style>
