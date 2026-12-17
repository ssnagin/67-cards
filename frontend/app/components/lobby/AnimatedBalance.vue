<script setup lang="ts">
const props = defineProps<{ balance: number; change: number; roundId: string }>()
const displayed = ref(props.balance)
let timer: ReturnType<typeof setTimeout> | undefined
let frame = 0
let generation = 0

function animate() {
  const current = ++generation
  clearTimeout(timer)
  cancelAnimationFrame(frame)
  const target = props.balance
  const from = target - props.change
  if (!props.change || window.matchMedia?.('(prefers-reduced-motion: reduce)').matches) { displayed.value = target; return }
  displayed.value = from
  // The result is already fixed by the server; animation only reveals that value.
  timer = setTimeout(() => {
    const start = performance.now()
    const step = (now: number) => {
      if (current !== generation) return
      const progress = Math.min(1, (now - start) / 700)
      displayed.value = Math.round(from + (target - from) * progress)
      if (progress < 1) frame = requestAnimationFrame(step)
      else displayed.value = target
    }
    frame = requestAnimationFrame(step)
  }, 500)
}
onMounted(() => {
  watch(() => [props.roundId, props.balance, props.change], animate, { immediate: true })
})
onBeforeUnmount(() => { generation++; clearTimeout(timer); cancelAnimationFrame(frame) })
</script>
<template><span :aria-label="`${balance} баллов`"><span aria-hidden="true">{{ displayed }} баллов</span></span></template>
