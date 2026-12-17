<script setup lang="ts">
import { useAuthSession } from '~/composables/auth/useAuthSession'

const props = defineProps<{ eventId: string; videoId?: string | null }>()
const emit = defineEmits<{ 'update:videoId': [id: string | null] }>()
const config = useRuntimeConfig()
const session = useAuthSession()
const busy = ref(false)
const error = ref('')
async function upload(event: Event) {
  const input = event.target as HTMLInputElement
  const file = input.files?.[0]
  input.value = ''
  if (!file) return
  if (file.size > 50 * 1024 * 1024 || !file.size) { error.value = 'Размер файла должен быть не больше 50 МБ.'; return }
  busy.value = true; error.value = ''
  try {
    const body = new FormData(); body.append('file', file)
    const headers = new Headers()
    const token = await session.ensureFreshToken()
    if (token) headers.set('Authorization', token)
    const response = await fetch(`${config.public.apiBase}/api/events/${props.eventId}/market-videos`, { method: 'POST', headers, body })
    if (!response.ok) { const result = await response.json().catch(() => null); throw new Error(result?.message || 'Не удалось загрузить видео.') }
    emit('update:videoId', (await response.json()).id)
  } catch (failure) { error.value = failure instanceof Error ? failure.message : 'Не удалось загрузить видео.' }
  finally { busy.value = false }
}
</script>

<template>
  <div class="rounded-control border-2 border-divider bg-surface p-3">
    <p class="text-sm font-bold">Видео раскрытия</p>
    <p class="mt-1 text-sm text-muted">MP4 с видео H.264, до 50 МБ и 5 минут. Видео покажется на экране презентации после команды ведущего.</p>
    <p v-if="videoId" class="mt-2 text-sm font-semibold text-sage-700" role="status">✓ Видео загружено</p>
    <label class="link mt-2 inline-flex min-h-11 cursor-pointer items-center focus-within:outline focus-within:outline-2 focus-within:outline-focus">
      {{ busy ? 'Загружаем…' : videoId ? 'Заменить видео' : 'Загрузить видео' }}
      <input type="file" accept="video/mp4,.mp4" class="sr-only" :disabled="busy" @change="upload">
    </label>
    <button v-if="videoId" type="button" class="btn-ghost ml-3" :disabled="busy" @click="emit('update:videoId', null)">Убрать видео</button>
    <p v-if="error" class="mt-2 text-sm text-danger" role="alert">{{ error }}</p>
  </div>
</template>
