<script setup lang="ts">
// Зацикленное конфетти на фоне главного экрана. Позиции детерминированные,
// чтобы не было расхождений между рендерами и случайных скачков.
const palette = ['#D95F3E', '#F29849', '#338E9B', '#7BAAA3', '#FCD6A6', '#1C4D71', '#B94B30']

const pieces = Array.from({ length: 30 }, (_, index) => ({
  style: {
    '--left': `${(index * 37 + 7) % 100}%`,
    '--delay': `${-((index * 13) % 90) / 10}s`,
    '--duration': `${7.5 + ((index * 5) % 6)}s`,
    '--drift': `${((index % 2 === 0 ? 1 : -1) * (18 + ((index * 11) % 42)))}px`,
    '--color': palette[index % palette.length],
    '--size': `${6 + ((index * 3) % 8)}px`,
  },
}))
</script>

<template>
  <div class="confetti-field" aria-hidden="true">
    <span
      v-for="(piece, index) in pieces"
      :key="index"
      class="confetti-piece"
      :class="[
        `confetti-piece--shape-${index % 3}`,
        `confetti-piece--kind-${index % 4}`,
      ]"
      :style="piece.style"
    />
  </div>
</template>

<style scoped>
.confetti-field {
  position: absolute;
  inset: 0;
  overflow: hidden;
  pointer-events: none;
}

.confetti-piece {
  position: absolute;
  top: -12vh;
  left: var(--left);
  width: var(--size);
  height: calc(var(--size) * 1.55);
  background: var(--color);
  opacity: 0;
  animation: confetti-fall var(--duration) linear var(--delay) infinite;
  will-change: transform, opacity;
}

.confetti-piece--shape-1 {
  border-radius: 50%;
  height: var(--size);
}

.confetti-piece--shape-2 {
  clip-path: polygon(50% 0%, 100% 100%, 0% 100%);
}

.confetti-piece--kind-1 { filter: brightness(1.05); }
.confetti-piece--kind-2 { opacity: 0.75; }
.confetti-piece--kind-3 { border-radius: 2px; }

@keyframes confetti-fall {
  0% {
    opacity: 0;
    transform: translate3d(0, -10vh, 0) rotate(0deg) scale(0.7);
  }
  10% {
    opacity: 0.9;
  }
  50% {
    transform: translate3d(var(--drift), 52vh, 0) rotate(210deg) scale(1);
  }
  90% {
    opacity: 0.8;
  }
  100% {
    opacity: 0;
    transform: translate3d(calc(var(--drift) * -0.6), 116vh, 0) rotate(460deg) scale(0.9);
  }
}

@media (prefers-reduced-motion: reduce) {
  .confetti-piece {
    display: none;
  }
}
</style>
