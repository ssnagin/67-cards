<script setup lang="ts">
// Лента «рулетки кейса»: результат уже определён сервером, компонент лишь строит ленту
// (caseReelStrip ставит выигрыш на фиксированную позицию CASE_REEL_WINNER_INDEX) и прокручивает
// её к этой позиции. При prefers-reduced-motion пропуск анимации — сразу к результату.
import { CASE_REEL_DURATION_MS, CASE_REEL_WINNER_INDEX, caseReelStrip } from '~/utils/content/case-reel.mjs'
import spriteUrl from '~/assets/case/skins-sprite.png'
type SkinReelItem = { id: string; title: string; spriteIndex: number; effect: string }
const props = defineProps<{ items: SkinReelItem[]; resultId?: string | null; display?: boolean }>()
const position = ref(0)
const animating = ref(false)
const imageFailed = ref(false)
const trackTransform = computed(() => {
  // Шаг прокрутки = ширина плитки + зазор; на экране презентации (display) плитки крупнее.
  const width = props.display ? 12 : 8
  return `rotateX(7deg) translateX(-${position.value * (width + 0.5) + width / 2}rem)`
})
let frame = 0
let timer: ReturnType<typeof setTimeout> | undefined
const items = computed(() => caseReelStrip(props.items, props.resultId))
// Прокрутка к результату: двойной requestAnimationFrame нужен, чтобы браузер успел отрисовать
// стартовое положение (position = 0) и затем включил CSS-transition — иначе анимация не проигнётся.
// По окончании анимации (CASE_REEL_DURATION_MS) transition выключается, чтобы лента «застыла».
watch(() => props.resultId, async result => {
  clearTimeout(timer)
  cancelAnimationFrame(frame)
  animating.value = false
  position.value = 0
  if (!result || !props.items.some(item => item.id === result)) return
  await nextTick()
  if (window.matchMedia('(prefers-reduced-motion: reduce)').matches) { position.value = CASE_REEL_WINNER_INDEX; return }
  frame = requestAnimationFrame(() => { frame = requestAnimationFrame(() => { animating.value = true; position.value = CASE_REEL_WINNER_INDEX }) })
  timer = setTimeout(() => { animating.value = false }, CASE_REEL_DURATION_MS)
}, { immediate: true })
// Зондируем спрайт отдельным Image: если он не загрузится, показываем плейсхолдеры «?» вместо битых фонов.
let imageProbe: HTMLImageElement | undefined
onMounted(() => { imageProbe = new Image(); imageProbe.onerror = () => { imageFailed.value = true }; imageProbe.src = spriteUrl })
onBeforeUnmount(() => { cancelAnimationFrame(frame); clearTimeout(timer); if (imageProbe) imageProbe.onerror = null })
</script>

<template>
  <div class="skin-reel" :class="{ 'skin-reel--display': display }" role="img" :aria-label="resultId ? 'Лента показывает результат, определённый сервером' : 'Ожидание результата'">
    <div v-if="items.length" class="skin-reel__track" :class="{ 'skin-reel__track--moving': animating }" :style="{ transform: trackTransform }" aria-hidden="true">
      <div v-for="(item, index) in items" :key="index" class="skin-reel__card">
        <span v-if="!imageFailed" class="skin-reel__image" :style="{ backgroundPosition: `${(item.spriteIndex % 3) * 50}% ${Math.floor(item.spriteIndex / 3) * 100}%` }" />
        <span v-else class="skin-reel__placeholder">?</span>
        <span class="skin-reel__title">{{ item.title }}</span>
        <span class="skin-reel__effect">{{ item.effect }}</span>
      </div>
    </div>
    <span v-else class="skin-reel__empty">Нет доступных наград</span>
    <span class="skin-reel__marker" aria-hidden="true" />
  </div>
</template>

<style scoped>
.skin-reel { --tile: 8rem; --gap: 0.5rem; position: relative; height: 11rem; overflow: hidden; border: 2px solid var(--color-divider); border-radius: 0.8rem; background: var(--color-canvas); perspective: 700px; }
.skin-reel--display { --tile: 12rem; height: 16rem; }
.skin-reel__track { position: absolute; top: 0.75rem; bottom: 0.75rem; left: 50%; display: flex; gap: var(--gap); width: max-content; transform-style: preserve-3d; }
.skin-reel__track--moving { transition: transform 4200ms cubic-bezier(0.12, 0.68, 0.12, 1); }
.skin-reel__card { display: flex; width: var(--tile); flex: 0 0 var(--tile); flex-direction: column; align-items: center; justify-content: center; gap: 0.25rem; overflow: hidden; border: 1px solid var(--color-divider); border-bottom: 4px solid var(--color-primary); border-radius: 0.5rem; background: var(--color-surface); padding: 0.5rem; color: var(--color-text); text-align: center; box-shadow: inset 0 0 1.2rem color-mix(in srgb, var(--color-divider) 35%, transparent); }
.skin-reel__image { width: 100%; min-height: 0; flex: 1 1 auto; background-image: url('~/assets/case/skins-sprite.png'); background-repeat: no-repeat; background-size: 300% 200%; }
.skin-reel__placeholder { display: grid; flex: 1 1 auto; place-items: center; font-size: 2.5rem; color: var(--color-primary); }
.skin-reel__title { display: -webkit-box; overflow: hidden; -webkit-box-orient: vertical; -webkit-line-clamp: 2; font-weight: 700; }
.skin-reel__effect { color: var(--color-muted); font-size: 0.8rem; }
.skin-reel__marker { position: absolute; z-index: 1; top: 0; bottom: 0; left: 50%; width: 3px; transform: translateX(-50%); background: var(--color-primary); box-shadow: 0 0 0.7rem color-mix(in srgb, var(--color-primary) 40%, transparent); }
.skin-reel__empty { display: grid; height: 100%; place-items: center; color: var(--color-muted); }
@media (prefers-reduced-motion: reduce) { .skin-reel__track--moving { transition: none; } }
</style>
