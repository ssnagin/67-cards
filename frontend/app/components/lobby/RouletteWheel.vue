<script setup lang="ts">
const props = defineProps<{ result: number | null }>()
const host = ref<HTMLElement>()
const failed = ref(false)
const ready = ref(false)
const order = [0,32,15,19,4,21,2,25,17,34,6,27,13,36,11,30,8,23,10,5,24,16,33,1,20,14,31,9,22,18,29,7,28,12,35,3,26]
const red = [1,3,5,7,9,12,14,16,18,19,21,23,25,27,30,32,34,36]
// Three.js is vendored as JavaScript; its runtime objects are disposed together.
// eslint-disable-next-line @typescript-eslint/no-explicit-any
let renderer: any, model: any, disposeScene: any, observer: ResizeObserver | undefined, media: MediaQueryList | undefined
let frame = 0, ended: ReturnType<typeof setTimeout> | undefined, stopped = false, started = 0, previous: number | null = null
function state(spin: boolean) { return { order, red, motion: !media?.matches, visible: spin ? previous : props.result, spin: spin && props.result !== null ? { started, duration: 5800, target: props.result } : null, win: false } }
function draw() { if (!renderer || !model) return; const active = model.frame(performance.now()); renderer.render(model.scene, model.camera); if (active.active) frame = requestAnimationFrame(draw) }
function contextLost(event: Event) { event.preventDefault(); failed.value = true; ready.value = false; cancelAnimationFrame(frame) }
function renderResult() {
  if (!model) return
  cancelAnimationFrame(frame); clearTimeout(ended)
  const spinning = props.result !== null && props.result !== previous && !media?.matches
  started = performance.now(); model.update(state(spinning)); draw()
  if (spinning) ended = setTimeout(() => { model?.update(state(false)); previous = props.result; draw() }, 5800)
  else previous = props.result
}
watch(() => props.result, renderResult)
onMounted(async () => {
  try {
    // Исходная сцена грузится только в браузере; при отказе WebGL остаётся CSS-запасной вариант.
    const [{ build }, studio] = await Promise.all([import('~/utils/roulette-scene/roulette.js'), import('~/utils/roulette-scene/studio.js')])
    if (stopped || !host.value) return
    const canvas = document.createElement('canvas'); const context = canvas.getContext('webgl2', { antialias: true, alpha: false })
    if (!context) throw new Error('WebGL2 unavailable')
    renderer = new studio.THREE.WebGLRenderer({ canvas, context }); renderer.outputColorSpace = studio.THREE.SRGBColorSpace; renderer.toneMapping = studio.THREE.ACESFilmicToneMapping; renderer.toneMappingExposure = 1.13
    disposeScene = studio.disposeScene; media = window.matchMedia('(prefers-reduced-motion: reduce)'); media.addEventListener('change', renderResult); canvas.addEventListener('webglcontextlost', contextLost); model = build(state(false)); host.value.append(canvas)
    observer = new ResizeObserver(() => { if (!host.value || !renderer || !model) return; const { width, height } = host.value.getBoundingClientRect(); if (!width || !height) return; renderer.setPixelRatio(Math.min(window.devicePixelRatio || 1, 1.65, Math.sqrt(1400000 / (width * height)))); renderer.setSize(width, height, false); model.camera.aspect = width / height; model.camera.zoom = Math.min(1, (width / height) / 1.13); model.camera.updateProjectionMatrix(); draw() })
    observer.observe(host.value); ready.value = true; renderResult()
  } catch { failed.value = true }
})
onBeforeUnmount(() => { stopped = true; cancelAnimationFrame(frame); clearTimeout(ended); observer?.disconnect(); media?.removeEventListener('change', renderResult); renderer?.domElement.removeEventListener('webglcontextlost', contextLost); if (model) disposeScene(model.scene); renderer?.dispose(); renderer?.forceContextLoss(); renderer?.domElement.remove() })
</script>

<template>
  <div class="roulette-wheel" role="img" :aria-label="result === null ? 'Колесо рулетки' : `Выпало число ${result}`">
    <div ref="host" class="roulette-scene" :class="{ invisible: !ready || failed }" aria-hidden="true" />
    <div v-if="!ready || failed" class="roulette-fallback" aria-hidden="true">{{ result ?? '✦' }}</div>
  </div>
</template>
<style scoped>
.roulette-wheel { position: relative; min-height: 18rem; height: min(60vw, 32rem); background: #171513; overflow: hidden; }
.roulette-scene { position: absolute; inset: 0; }
.roulette-scene :deep(canvas) { width: 100%; height: 100%; display: block; }
.roulette-fallback { position: absolute; left: 50%; top: 50%; transform: translate(-50%,-50%); display: grid; place-items: center; width: min(65%, 17rem); aspect-ratio: 1; border: 1rem solid #a87c38; border-radius: 50%; background: repeating-conic-gradient(#a11d26 0deg 9.73deg,#171717 9.73deg 19.46deg); color: white; font-size: 4rem; font-weight: 700; }
</style>
