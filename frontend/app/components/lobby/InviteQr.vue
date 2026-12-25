<script setup lang="ts">
import QRCode from 'qrcode'

const props = defineProps<{ url: string }>()
// Генерируем QR локально: URL приглашения никуда не отправляется (в отличие от внешних QR-сервисов).
const qr = computed(() => {
  if (!props.url) return null
  try { return QRCode.create(props.url, { errorCorrectionLevel: 'M' }).modules }
  catch { return null }
})
const cells = computed(() => {
  if (!qr.value) return ''
  const result: string[] = []
  for (let row = 0; row < qr.value.size; row++) {
    for (let column = 0; column < qr.value.size; column++) {
      if (qr.value.get(row, column)) result.push(`M${column + 4} ${row + 4}h1v1h-1z`)
    }
  }
  return result.join('')
})
</script>

<template>
  <svg v-if="qr" :viewBox="`0 0 ${qr.size + 8} ${qr.size + 8}`" role="img" aria-label="QR-код для входа в игру" class="h-auto w-full max-w-full bg-white" shape-rendering="crispEdges">
    <rect width="100%" height="100%" fill="white" />
    <path :d="cells" fill="black" />
  </svg>
  <p v-else class="text-sm text-muted" role="status">QR-код недоступен. Используйте код игры или ссылку.</p>
</template>
