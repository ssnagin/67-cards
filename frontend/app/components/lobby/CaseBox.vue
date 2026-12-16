<script setup lang="ts">
// Decorative case box. The server has already fixed every roll; this component only visualises
// waiting, the reveal and the resulting tone. State text is always rendered outside it.
defineProps<{ state?: 'idle' | 'spinning' | 'open'; tone?: 'positive' | 'negative' | 'neutral'; size?: 'panel' | 'display' }>()
</script>

<template>
  <div
    class="case-stage"
    :class="[`case-stage--${size ?? 'panel'}`, `case-stage--${state ?? 'idle'}`, state === 'open' ? `case-stage--${tone ?? 'neutral'}` : '']"
    aria-hidden="true"
  >
    <span class="case-rays" />
    <span v-for="n in 6" :key="n" class="case-spark" :class="`case-spark--${n}`" />
    <div class="case-box">
      <div class="case-lid"><span class="case-lid__stripe" /></div>
      <div class="case-body">
        <span class="case-body__light" />
        <span class="case-body__band" />
        <span class="case-body__mark">?</span>
      </div>
    </div>
    <span class="case-shadow" />
  </div>
</template>

<style scoped>
.case-stage {
  --case-font: 0.85rem;
  --case-accent: var(--color-link);
  position: relative;
  display: grid;
  place-items: center;
  width: 14em;
  height: 11em;
  margin-inline: auto;
  font-size: var(--case-font);
  pointer-events: none;
  user-select: none;
}
.case-stage--display { --case-font: 2.2rem; }
.case-stage--positive { --case-accent: var(--color-warning); }
.case-stage--negative { --case-accent: var(--color-danger); }
.case-stage--neutral { --case-accent: var(--color-link); }

.case-box {
  position: relative;
  z-index: 1;
  width: 8em;
  height: 7em;
  margin-top: 1.2em;
  perspective: 22em;
}
.case-body {
  position: absolute;
  inset: 2em 0 0 0;
  overflow: hidden;
  border: 0.14em solid rgba(255, 255, 255, 0.24);
  border-radius: 0.9em;
  background: linear-gradient(160deg, #8b5cf6 0%, #5b21b6 55%, #34116d 100%);
  box-shadow: inset 0 0.12em 0 rgba(255, 255, 255, 0.28), 0 0.9em 2.2em rgba(0, 0, 0, 0.45);
}
.case-body__light {
  position: absolute;
  inset: 0;
  opacity: 0;
  background: radial-gradient(ellipse at 50% 0%, var(--case-accent) 0%, transparent 68%);
}
.case-body__band {
  position: absolute;
  top: -10%;
  bottom: -10%;
  left: 50%;
  width: 1.7em;
  transform: translateX(-50%);
  background: linear-gradient(90deg, #e2a93a 0%, #ffe08a 50%, #d99a2b 100%);
  box-shadow: 0 0 0.6em rgba(0, 0, 0, 0.25);
}
.case-body__mark {
  position: absolute;
  inset: 0;
  z-index: 1;
  display: grid;
  place-items: center;
  font-family: 'Unbounded', sans-serif;
  font-size: 2.3em;
  font-weight: 800;
  line-height: 1;
  color: #2a1454;
}
.case-lid {
  position: absolute;
  z-index: 2;
  top: 1.15em;
  left: -0.35em;
  right: -0.35em;
  height: 1.95em;
  border: 0.14em solid rgba(255, 255, 255, 0.3);
  border-radius: 0.85em;
  background: linear-gradient(160deg, #b49bff 0%, #7c3aed 45%, #5b21b6 100%);
  box-shadow: inset 0 0.12em 0 rgba(255, 255, 255, 0.35), 0 0.35em 0.8em rgba(0, 0, 0, 0.3);
  transform-origin: 50% 100%;
  transform-style: preserve-3d;
}
.case-lid__stripe {
  position: absolute;
  top: 0;
  bottom: 0;
  left: 50%;
  width: 1.7em;
  transform: translateX(-50%);
  background: linear-gradient(90deg, #e2a93a 0%, #ffe08a 50%, #d99a2b 100%);
  opacity: 0.95;
}
.case-shadow {
  position: absolute;
  bottom: 0.7em;
  left: 50%;
  z-index: 0;
  width: 8.5em;
  height: 1.3em;
  margin-left: -4.25em;
  border-radius: 50%;
  background: rgba(0, 0, 0, 0.5);
  filter: blur(0.35em);
}
.case-rays {
  position: absolute;
  top: 56%;
  left: 50%;
  z-index: 0;
  width: 14em;
  height: 14em;
  margin: -7em 0 0 -7em;
  border-radius: 50%;
  opacity: 0;
  background: repeating-conic-gradient(from 0deg, var(--case-accent) 0deg 8deg, transparent 8deg 30deg);
  -webkit-mask-image: radial-gradient(circle, rgba(0, 0, 0, 0.95) 0%, transparent 70%);
  mask-image: radial-gradient(circle, rgba(0, 0, 0, 0.95) 0%, transparent 70%);
}
.case-spark {
  position: absolute;
  top: 52%;
  left: 50%;
  z-index: 2;
  width: 0.45em;
  height: 0.45em;
  margin: -0.225em;
  border-radius: 50%;
  background: var(--case-accent);
  box-shadow: 0 0 0.6em var(--case-accent);
  opacity: 0;
}
.case-spark--1 { --dx: -5.2em; --dy: -3.6em; --delay: 0ms; }
.case-spark--2 { --dx: 5.4em; --dy: -4.4em; --delay: 70ms; }
.case-spark--3 { --dx: 6.2em; --dy: 0.8em; --delay: 140ms; width: 0.35em; height: 0.35em; }
.case-spark--4 { --dx: -6.1em; --dy: 1.2em; --delay: 210ms; width: 0.35em; height: 0.35em; }
.case-spark--5 { --dx: 2.4em; --dy: -6.2em; --delay: 60ms; width: 0.3em; height: 0.3em; }
.case-spark--6 { --dx: -2.8em; --dy: -5.8em; --delay: 180ms; width: 0.3em; height: 0.3em; }

/* Waiting: the closed box floats gently to show that the stage is alive but nothing is happening yet. */
.case-stage--idle .case-box { animation: case-float 3000ms ease-in-out infinite; }
.case-stage--idle .case-rays { opacity: 0.12; }

/* Reveal: shake grows, the box hops, the lid opens and sparks fly out. Ends fully open. */
.case-stage--spinning .case-box { animation: case-shake 2400ms cubic-bezier(0.22, 0.8, 0.3, 1) both; }
.case-stage--spinning .case-lid { animation: case-lid-open 2400ms cubic-bezier(0.3, 0.9, 0.35, 1) both; }
.case-stage--spinning .case-rays { animation: case-rays 2400ms ease-out both; }
.case-stage--spinning .case-spark { animation: case-spark 900ms cubic-bezier(0.15, 0.7, 0.3, 1) both; animation-delay: calc(1250ms + var(--delay, 0ms)); }
.case-stage--spinning .case-body__light { animation: case-light 2400ms ease-out both; }
.case-stage--spinning .case-shadow { animation: case-shadow 2400ms ease-in-out both; }

/* Result: the lid stays open and the light breathes in the tone of the outcome. */
.case-stage--open .case-lid { transform: translateY(-0.55em) rotateX(-112deg); }
.case-stage--open .case-body__light { opacity: 0.85; }
.case-stage--open .case-body__mark { opacity: 0; }
.case-stage--open .case-rays { opacity: 0.45; animation: case-rays-idle 9000ms linear infinite; }

@keyframes case-float {
  0%, 100% { transform: translateY(0) rotate(-1deg); }
  50% { transform: translateY(-0.4em) rotate(1deg); }
}
@keyframes case-shake {
  0%, 6% { transform: translateY(0) rotate(0); }
  10% { transform: translateY(-0.15em) rotate(-4deg); }
  14% { transform: translateY(0.05em) rotate(4deg); }
  18% { transform: translateY(-0.2em) rotate(-5deg); }
  22% { transform: translateY(0.05em) rotate(5deg); }
  26% { transform: translateY(-0.22em) rotate(-6deg); }
  30% { transform: translateY(0.08em) rotate(6deg); }
  34% { transform: translateY(-0.28em) rotate(-7deg); }
  38% { transform: translateY(0.1em) rotate(7deg); }
  42% { transform: translateY(-0.3em) rotate(-8deg); }
  47% { transform: translateY(0.1em) scale(1.06, 0.88) rotate(6deg); }
  53% { transform: translateY(0.12em) scale(1.1, 0.82) rotate(0deg); }
  64% { transform: translateY(-2.1em) scale(0.96, 1.08) rotate(0deg); }
  75% { transform: translateY(0) scale(1.08, 0.9) rotate(0deg); }
  84% { transform: translateY(0) scale(0.97, 1.04) rotate(0deg); }
  92%, 100% { transform: translateY(0) scale(1) rotate(0deg); }
}
@keyframes case-lid-open {
  0%, 50% { transform: translateY(0) rotateX(0deg); }
  58% { transform: translateY(-0.15em) rotateX(-14deg); }
  74%, 100% { transform: translateY(-0.55em) rotateX(-112deg); }
}
@keyframes case-rays {
  0% { opacity: 0; transform: scale(0.4) rotate(0deg); }
  45% { opacity: 0.25; }
  72% { opacity: 0.65; transform: scale(1.15) rotate(75deg); }
  100% { opacity: 0.45; transform: scale(1) rotate(110deg); }
}
@keyframes case-rays-idle {
  from { transform: scale(1) rotate(0deg); }
  to { transform: scale(1.04) rotate(360deg); }
}
@keyframes case-spark {
  0% { opacity: 0; transform: translate(0, 0) scale(0.4); }
  20% { opacity: 1; }
  100% { opacity: 0; transform: translate(var(--dx), var(--dy)) scale(1.1); }
}
@keyframes case-light {
  0%, 52% { opacity: 0; }
  70% { opacity: 0.95; }
  100% { opacity: 0.85; }
}
@keyframes case-shadow {
  0%, 52% { transform: scale(1); opacity: 0.85; }
  64% { transform: scale(0.7); opacity: 0.45; }
  78%, 100% { transform: scale(1); opacity: 0.85; }
}
@media (prefers-reduced-motion: reduce) {
  .case-stage, .case-stage * { animation: none !important; transition: none !important; }
  .case-stage--spinning .case-lid { transform: translateY(-0.55em) rotateX(-112deg); }
  .case-stage--spinning .case-body__light { opacity: 0.85; }
  .case-stage--spinning .case-body__mark { opacity: 0; }
  .case-stage--spinning .case-rays { opacity: 0.45; }
}
</style>
