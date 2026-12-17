<script setup lang="ts">
import { useAuthSession } from '~/composables/auth/useAuthSession'

const props = defineProps<{ path: string; playerToken?: string; alt?: string }>()
const config = useRuntimeConfig()
const session = useAuthSession()
const url = ref('')
const failed = ref(false)
let generation = 0
watch(() => [props.path, props.playerToken], async () => {
  const current = ++generation
  if (url.value) URL.revokeObjectURL(url.value)
  url.value = ''
  failed.value = false
  if (!props.path) return
  const headers = new Headers()
  if (props.playerToken) headers.set('X-Player-Token', props.playerToken)
  else {
    const token = await session.ensureFreshToken()
    if (token) headers.set('Authorization', token)
  }
  try {
    const response = await fetch(`${config.public.apiBase}${props.path}`, { headers })
    if (!response.ok) throw new Error('Image unavailable')
    const blob = await response.blob()
    if (current === generation) url.value = URL.createObjectURL(blob)
  } catch { if (current === generation) failed.value = true }
}, { immediate: true })
onBeforeUnmount(() => { generation++; if (url.value) URL.revokeObjectURL(url.value) })
</script>

<template>
  <img v-if="url" :src="url" :alt="alt || 'Изображение'" class="my-2 max-h-96 max-w-full rounded-control object-contain">
  <p v-else-if="failed" class="text-muted" role="status">Не удалось загрузить изображение</p>
  <p v-else class="text-muted" role="status">Загрузка изображения…</p>
</template>
