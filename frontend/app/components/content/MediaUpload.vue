<script setup lang="ts">
import MediaImage from '~/components/content/MediaImage.vue'
import { useAuthSession } from '~/composables/auth/useAuthSession'
import AppIcon from '~/components/base/AppIcon.vue'
const props = defineProps<{ path: string; imageId?: string | null }>()
const emit = defineEmits<{ 'update:imageId': [id: string | null] }>()
const config = useRuntimeConfig()
const session = useAuthSession()
const busy = ref(false)
const error = ref('')
const uploadLabel = computed(() => props.imageId ? 'Заменить изображение' : 'Добавить изображение')

async function uploadFile(file: File) {
  if (busy.value) return
  if (file.size > 10 * 1024 * 1024) {
    error.value = 'Размер изображения не должен превышать 10 МБ'
    return
  }
  if (!['image/jpeg', 'image/png'].includes(file.type)) {
    error.value = 'Выберите изображение JPEG или PNG'
    return
  }
  busy.value = true
  error.value = ''
  const body = new FormData()
  body.append('file', file)
  try {
    const headers = new Headers()
    const token = await session.ensureFreshToken()
    if (token) headers.set('Authorization', token)
    const response = await fetch(`${config.public.apiBase}${props.path}`, { method: 'POST', headers, body })
    if (!response.ok) {
      const data = await response.json().catch(() => null)
      throw new Error(data?.message || 'Не удалось загрузить изображение')
    }
    const result = await response.json()
    emit('update:imageId', result.id)
  } catch (failure) {
    error.value = failure instanceof Error ? failure.message : 'Не удалось загрузить изображение'
  }
  finally { busy.value = false }
}

async function upload(event: Event) {
  const input = event.target as HTMLInputElement
  const file = input.files?.[0]
  input.value = ''
  if (!file) return
  await uploadFile(file)
}

async function handlePaste(event: ClipboardEvent) {
  if (busy.value) return

  const items = event.clipboardData?.items
  if (!items) return

  for (let i = 0; i < items.length; i++) {
    const item = items[i]
    if (item?.kind === 'file') {
      const file = item.getAsFile()
      if (file && (file.type === 'image/png' || file.type === 'image/jpeg')) {
        event.preventDefault()
        await uploadFile(file)
        return
      }
    }
  }
  // Если в буфере нет изображения, показываем ошибку
  error.value = 'В буфере обмена должно быть изображение в формате JPEG или PNG'
}
</script>

<template>
  <div class="my-3 rounded-control focus-visible:outline focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-focus" tabindex="0" role="group" aria-label="Изображение. Для вставки скопированного изображения нажмите Ctrl или Command и V" @paste="handlePaste">
    <MediaImage v-if="imageId" :path="`${path}/${imageId}`" />
    <div class="mt-2 flex flex-wrap items-center gap-2">
      <label
        class="btn-secondary cursor-pointer border-dashed text-brand-primary focus-within:outline focus-within:outline-2 focus-within:outline-focus"
        :title="`${uploadLabel} (JPEG или PNG, до 10 МБ)`"
      >
        <AppIcon name="image" :size="18" />
        <span>{{ uploadLabel }}</span>
        <input
          type="file"
          accept="image/jpeg,image/png"
          class="sr-only"
          :aria-label="uploadLabel"
          :disabled="busy"
          @change="upload"
        >
      </label>
      <button v-if="imageId" type="button" class="icon-btn text-danger" aria-label="Удалить изображение" title="Удалить изображение" :disabled="busy" @click="emit('update:imageId', null)">
        <AppIcon name="trash" :size="18" />
      </button>
      <span v-if="busy" class="text-sm text-muted" role="status">Загрузка…</span>
    </div>
    <p class="mt-1 text-xs leading-5 text-muted">JPEG или PNG, до 10 МБ. Выберите файл или вставьте изображение из буфера: Ctrl+V / ⌘V.</p>
    <p v-if="error" class="text-danger" role="alert">{{ error }}</p>
  </div>
</template>
