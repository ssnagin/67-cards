<script setup lang="ts">
import AppIcon from '~/components/base/AppIcon.vue'

const props = defineProps<{ message: string; retryable?: boolean; busy?: boolean }>()
const emit = defineEmits<{ retry: [] }>()
const visible = ref(false)
let timer: ReturnType<typeof setTimeout> | undefined

// Скрываем только уведомление: состояние ошибки остаётся у вызывающего компонента.
watch(() => props.message, message => {
  clearTimeout(timer)
  visible.value = !!message
  if (message) timer = setTimeout(() => { visible.value = false }, 5000)
}, { immediate: true })
onBeforeUnmount(() => clearTimeout(timer))

function close() {
  clearTimeout(timer)
  visible.value = false
}
</script>

<template>
  <Teleport to="body">
    <div v-if="visible" class="fixed inset-x-4 top-4 z-[100] mx-auto flex max-w-xl items-start gap-3 rounded-control border-2 border-danger/40 bg-red-50 p-4 text-sm text-danger shadow-retro-lg" role="alert">
      <AppIcon name="warning" :size="18" class="mt-0.5 shrink-0" />
      <p class="min-w-0 flex-1 break-words leading-5">{{ message }}</p>
      <button v-if="retryable" type="button" class="btn-secondary !min-h-11 !px-3" :disabled="busy" @click="emit('retry')">Повторить</button>
      <button type="button" class="icon-btn shrink-0" aria-label="Закрыть уведомление" @click="close"><AppIcon name="xmark" :size="16" /></button>
    </div>
  </Teleport>
</template>
