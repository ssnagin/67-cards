<script setup lang="ts">
// Декоративное 3D-лого: плитка «67» и веер из трёх игральных карт (6, 7, дама).
// Вращение и hover-эффекты полностью на CSS, без внешних ассетов и библиотек.
</script>

<template>
  <div class="hero-logo" role="img" aria-label="67 Cards: плитка 67 и веер из карт — шестёрка пик, семёрка червей и дама бубен">
    <div class="hero-logo__halo" aria-hidden="true" />
    <div class="hero-logo__scene" aria-hidden="true">
      <div class="hero-logo__rotor">
        <div class="tile-shell">
          <div class="logo-tile">
            <span class="logo-tile__core" />
            <div class="tile-face tile-face--front">
              <span class="tile-suit-corner tile-suit-corner--tl">♠</span>
              <span class="tile-suit-corner tile-suit-corner--tr">♥</span>
              <span class="tile-caption">CARDS</span>
              <span class="tile-number">67</span>
              <span class="tile-suits">♦ ♣ ♥ ♠</span>
              <span class="tile-shine" />
            </div>
            <div class="tile-face tile-face--back">
              <span class="tile-back-star">★</span>
              <span class="tile-back-text">67 CARDS</span>
            </div>
          </div>
        </div>

        <!-- Карта 6 пик -->
        <div class="hero-card hero-card--6">
          <div class="hero-card__float">
            <div class="card-face card-face--front">
              <span class="card-corner card-corner--tl"><b>6</b><i>♠</i></span>
              <span class="card-center card-center--black">♠</span>
              <span class="card-corner card-corner--br"><b>6</b><i>♠</i></span>
              <span class="card-sheen" />
            </div>
            <div class="card-face card-face--back">
              <span class="card-back-mark">67</span>
            </div>
          </div>
        </div>

        <!-- Карта 7 червей -->
        <div class="hero-card hero-card--7">
          <div class="hero-card__float">
            <div class="card-face card-face--front">
              <span class="card-corner card-corner--tl"><b>7</b><i>♥</i></span>
              <span class="card-center card-center--red">♥</span>
              <span class="card-corner card-corner--br"><b>7</b><i>♥</i></span>
              <span class="card-sheen" />
            </div>
            <div class="card-face card-face--back">
              <span class="card-back-mark">67</span>
            </div>
          </div>
        </div>

        <!-- Дама бубен -->
        <div class="hero-card hero-card--q">
          <div class="hero-card__float">
            <div class="card-face card-face--front">
              <span class="card-corner card-corner--tl"><b>Q</b><i>♦</i></span>
              <span class="card-center card-center--red">♦</span>
              <span class="card-corner card-corner--br"><b>Q</b><i>♦</i></span>
              <span class="card-sheen" />
            </div>
            <div class="card-face card-face--back">
              <span class="card-back-mark">67</span>
            </div>
          </div>
        </div>
      </div>

      <!-- Вспышки и звёздочки, вылетающие при наведении -->
      <div class="hover-burst">
        <span v-for="index in 10" :key="index" class="hover-spark" :class="`hover-spark--${index}`">
          <span class="hover-spark__dot" />
        </span>
      </div>
    </div>
  </div>
</template>

<style scoped>
.hero-logo {
  position: relative;
  display: grid;
  place-items: center;
  width: min(88vw, 380px);
  aspect-ratio: 1 / 0.95;
  user-select: none;
}

.hero-logo__halo {
  position: absolute;
  inset: 8% 2%;
  border-radius: 50%;
  background:
    radial-gradient(circle at 50% 45%, rgba(252, 214, 166, 0.85), rgba(252, 214, 166, 0.25) 42%, transparent 68%);
  filter: blur(2px);
  animation: halo-breathe 5.5s ease-in-out infinite;
  pointer-events: none;
}

.hero-logo__scene {
  position: relative;
  width: 100%;
  height: 100%;
  perspective: 950px;
  perspective-origin: 50% 42%;
}

.hero-logo__rotor {
  position: absolute;
  inset: 0;
  transform-style: preserve-3d;
  animation: logo-spin 16s linear infinite;
  will-change: transform;
}

/* ---------- Плитка 67 ---------- */

.tile-shell {
  position: absolute;
  top: 4%;
  left: 50%;
  width: 152px;
  height: 180px;
  margin-left: -76px;
  transform-style: preserve-3d;
  transition: transform 420ms cubic-bezier(0.34, 1.56, 0.64, 1);
}

.logo-tile {
  position: absolute;
  inset: 0;
  transform-style: preserve-3d;
}

.logo-tile__core {
  position: absolute;
  inset: 4px;
  border-radius: 1.4rem;
  background: linear-gradient(145deg, #85321f 0%, #163d5b 100%);
  transform: translateZ(0);
}

.tile-face {
  position: absolute;
  inset: 0;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  overflow: hidden;
  border-radius: 1.5rem;
  border: 3px solid #fde7cf;
  backface-visibility: hidden;
  -webkit-backface-visibility: hidden;
}

.tile-face--front {
  transform: translateZ(14px);
  background:
    radial-gradient(circle at 24% 15%, rgba(255, 255, 255, 0.24), transparent 32%),
    linear-gradient(150deg, #d95f3e 0%, #b94b30 55%, #a03e26 100%);
  box-shadow:
    inset 0 0 0 3px rgba(255, 249, 240, 0.18),
    0 14px 22px rgba(28, 77, 113, 0.28);
}

.tile-face--back {
  transform: rotateY(180deg) translateZ(14px);
  gap: 6px;
  background:
    repeating-linear-gradient(45deg, rgba(255, 249, 240, 0.09) 0 8px, transparent 8px 16px),
    linear-gradient(150deg, #1c4d71 0%, #163d5b 60%, #0e2538 100%);
  box-shadow:
    inset 0 0 0 3px rgba(252, 214, 166, 0.2),
    0 14px 22px rgba(28, 77, 113, 0.25);
}

.tile-suit-corner {
  position: absolute;
  top: 12px;
  font-size: 14px;
  color: #fcd6a6;
}

.tile-suit-corner--tl { left: 15px; }
.tile-suit-corner--tr { right: 15px; }

.tile-caption {
  font-family: 'Unbounded', 'Russo One', sans-serif;
  font-size: 9px;
  font-weight: 700;
  letter-spacing: 0.28em;
  color: #fde7cf;
  opacity: 0.85;
}

.tile-number {
  position: relative;
  margin-top: 2px;
  font-family: 'Russo One', 'Unbounded', sans-serif;
  font-size: 68px;
  line-height: 0.95;
  letter-spacing: 0.02em;
  color: #fff9f0;
  text-shadow:
    0 3px 0 #85321f,
    0 8px 14px rgba(59, 19, 12, 0.35);
  transition: transform 420ms cubic-bezier(0.34, 1.56, 0.64, 1), text-shadow 300ms ease;
}

.tile-suits {
  margin-top: 6px;
  font-size: 12px;
  letter-spacing: 0.3em;
  color: #fcd6a6;
}

.tile-shine {
  position: absolute;
  top: -40%;
  left: -75%;
  width: 46%;
  height: 190%;
  background: linear-gradient(90deg, transparent, rgba(255, 249, 240, 0.55), transparent);
  transform: rotate(18deg);
  animation: tile-glint 6s ease-in-out infinite;
  pointer-events: none;
}

.tile-back-star {
  font-size: 42px;
  line-height: 1;
  color: #fcd6a6;
  text-shadow: 0 3px 0 rgba(14, 37, 56, 0.8);
}

.tile-back-text {
  font-family: 'Unbounded', sans-serif;
  font-size: 10px;
  font-weight: 700;
  letter-spacing: 0.24em;
  color: #fde7cf;
  opacity: 0.85;
}

/* ---------- Игральные карты ---------- */

.hero-card {
  position: absolute;
  top: 45%;
  left: 50%;
  width: 92px;
  height: 134px;
  margin-left: -46px;
  transform-style: preserve-3d;
  transition: transform 460ms cubic-bezier(0.34, 1.56, 0.64, 1);
}

.hero-card--6 {
  --fan-tx: -86px;
  --fan-ty: 10px;
  --fan-rot: -19deg;
  z-index: 1;
  transform: translate3d(var(--fan-tx), var(--fan-ty), 4px) rotate(var(--fan-rot));
}

.hero-card--7 {
  --fan-tx: 0px;
  --fan-ty: 24px;
  --fan-rot: 0deg;
  z-index: 2;
  transform: translate3d(var(--fan-tx), var(--fan-ty), 22px) rotate(var(--fan-rot));
}

.hero-card--q {
  --fan-tx: 86px;
  --fan-ty: 10px;
  --fan-rot: 19deg;
  z-index: 1;
  transform: translate3d(var(--fan-tx), var(--fan-ty), 4px) rotate(var(--fan-rot));
}

.hero-card__float {
  position: absolute;
  inset: 0;
  transform-style: preserve-3d;
  animation: card-float 4.6s ease-in-out infinite;
}

.hero-card--6 .hero-card__float { animation-delay: -1.2s; }
.hero-card--7 .hero-card__float { animation-delay: -2.6s; }
.hero-card--q .hero-card__float { animation-delay: -3.8s; }

.card-face {
  position: absolute;
  inset: 0;
  overflow: hidden;
  border-radius: 0.75rem;
  backface-visibility: hidden;
  -webkit-backface-visibility: hidden;
}

.card-face--front {
  display: grid;
  place-items: center;
  border: 2px solid #1c4d71;
  background:
    radial-gradient(circle at 30% 18%, #ffffff 0%, #fff9f0 45%, #fde7cf 100%);
  box-shadow:
    0 10px 16px rgba(28, 77, 113, 0.24),
    inset 0 0 0 2px rgba(255, 255, 255, 0.65);
}

.card-face--back {
  display: grid;
  place-items: center;
  border: 2px solid #fcd6a6;
  transform: rotateY(180deg);
  background:
    repeating-linear-gradient(45deg, rgba(252, 214, 166, 0.16) 0 6px, transparent 6px 12px),
    repeating-linear-gradient(-45deg, rgba(252, 214, 166, 0.16) 0 6px, transparent 6px 12px),
    linear-gradient(145deg, #2a7480 0%, #1c4d71 55%, #123049 100%);
  box-shadow: 0 10px 16px rgba(28, 77, 113, 0.25);
}

.card-back-mark {
  display: grid;
  width: 36px;
  height: 36px;
  place-items: center;
  border: 2px solid #fcd6a6;
  border-radius: 999px;
  font-family: 'Russo One', sans-serif;
  font-size: 11px;
  color: #fcd6a6;
  background: rgba(8, 24, 38, 0.24);
}

.card-corner {
  position: absolute;
  display: flex;
  flex-direction: column;
  align-items: center;
  font-family: 'Russo One', 'Unbounded', sans-serif;
  line-height: 0.95;
}

.card-corner b {
  font-size: 16px;
  font-weight: 400;
}

.card-corner i {
  font-style: normal;
  font-size: 11px;
}

.card-corner--tl { top: 6px; left: 7px; }
.card-corner--br { right: 7px; bottom: 6px; transform: rotate(180deg); }

.card-corner--tl b,
.card-corner--tl i { color: #163a56; }
.card-corner--br b,
.card-corner--br i { color: #163a56; }

.card-center {
  font-size: 44px;
  line-height: 1;
  text-shadow: 0 2px 0 rgba(28, 77, 113, 0.16);
}

.card-center--black { color: #163a56; }
.card-center--red { color: #b94b30; }

.card-sheen {
  position: absolute;
  inset: -30% -80%;
  background: linear-gradient(105deg, transparent 42%, rgba(255, 255, 255, 0.72) 50%, transparent 58%);
  transform: translateX(-70%);
  animation: card-sheen-sweep 7s ease-in-out infinite;
  pointer-events: none;
}

.hero-card--7 .card-sheen { animation-delay: -2.4s; }
.hero-card--q .card-sheen { animation-delay: -4.8s; }

/* ---------- Hover: карты раскрываются, плитка подпрыгивает, летят искры ---------- */

.hero-logo:hover .hero-card--6 {
  transform: translate3d(-124px, -16px, 46px) rotate(-30deg) rotateY(-8deg);
}

.hero-logo:hover .hero-card--7 {
  transform: translate3d(0px, -34px, 72px) rotate(0deg) rotateY(0deg) scale(1.06);
}

.hero-logo:hover .hero-card--q {
  transform: translate3d(124px, -16px, 46px) rotate(30deg) rotateY(8deg);
}

.hero-logo:hover .tile-shell {
  transform: translate3d(0, -14px, 34px) rotateX(6deg) rotateZ(-3deg) scale(1.06);
}

.hero-logo:hover .tile-number {
  transform: scale(1.08) rotate(-2deg);
  text-shadow:
    0 4px 0 #85321f,
    0 10px 18px rgba(59, 19, 12, 0.42);
}

.hero-logo:hover .hero-card__float {
  animation-duration: 2.1s;
}

.hero-logo:hover .card-sheen {
  animation-duration: 1.6s;
}

.hover-burst {
  position: absolute;
  top: 46%;
  left: 50%;
  width: 0;
  height: 0;
  transform-style: preserve-3d;
  pointer-events: none;
}

.hover-spark {
  position: absolute;
  top: -4px;
  left: -4px;
  width: 8px;
  height: 8px;
  opacity: 0;
}

.hover-spark__dot {
  display: block;
  width: 100%;
  height: 100%;
  border-radius: 2px;
  background: var(--spark-color, #d95f3e);
  box-shadow: 0 0 10px rgba(252, 214, 166, 0.9);
}

.hero-logo:hover .hover-spark {
  animation-name: hover-spark-fly;
  animation-duration: 1.1s;
  animation-timing-function: cubic-bezier(0.16, 0.84, 0.44, 1);
  animation-iteration-count: infinite;
}

.hover-spark--1 { --tx: -132px; --ty: -104px; --spark-color: #d95f3e; animation-delay: 0s; }
.hover-spark--2 { --tx: 118px; --ty: -98px; --spark-color: #338e9b; animation-delay: 0.08s; }
.hover-spark--3 { --tx: -152px; --ty: -18px; --spark-color: #f29849; animation-delay: 0.16s; }
.hover-spark--4 { --tx: 146px; --ty: -12px; --spark-color: #7baaa3; animation-delay: 0.24s; }
.hover-spark--5 { --tx: -98px; --ty: 106px; --spark-color: #1c4d71; animation-delay: 0.32s; }
.hover-spark--6 { --tx: 104px; --ty: 110px; --spark-color: #b94b30; animation-delay: 0.4s; }
.hover-spark--7 { --tx: -36px; --ty: -134px; --spark-color: #fcd6a6; animation-delay: 0.48s; }
.hover-spark--8 { --tx: 42px; --ty: -126px; --spark-color: #d95f3e; animation-delay: 0.56s; }
.hover-spark--9 { --tx: 0px; --ty: 124px; --spark-color: #338e9b; animation-delay: 0.64s; }
.hover-spark--10 { --tx: 72px; --ty: 48px; --spark-color: #f29849; animation-delay: 0.72s; }

/* ---------- Keyframes ---------- */

@keyframes logo-spin {
  0% { transform: rotateX(-7deg) rotateY(0deg); }
  100% { transform: rotateX(-7deg) rotateY(360deg); }
}

@keyframes halo-breathe {
  0%, 100% { transform: scale(0.94); opacity: 0.8; }
  50% { transform: scale(1.06); opacity: 1; }
}

@keyframes card-float {
  0%, 100% { transform: translateY(0) rotateX(0deg); }
  50% { transform: translateY(-8px) rotateX(4deg); }
}

@keyframes tile-glint {
  0%, 62% { left: -75%; opacity: 0; }
  70% { opacity: 0.9; }
  92% { left: 130%; opacity: 0; }
  100% { left: 130%; opacity: 0; }
}

@keyframes card-sheen-sweep {
  0%, 58% { transform: translateX(-70%); opacity: 0; }
  68% { opacity: 0.85; }
  88% { transform: translateX(70%); opacity: 0; }
  100% { transform: translateX(70%); opacity: 0; }
}

@keyframes hover-spark-fly {
  0% {
    opacity: 0;
    transform: translate3d(0, 0, 0) scale(0.4) rotate(0deg);
  }
  18% {
    opacity: 1;
  }
  100% {
    opacity: 0;
    transform: translate3d(var(--tx), var(--ty), 60px) scale(1.15) rotate(220deg);
  }
}

@media (max-width: 420px) {
  .tile-shell {
    width: 132px;
    height: 156px;
    margin-left: -66px;
  }

  .tile-number { font-size: 58px; }

  .hero-card {
    width: 80px;
    height: 118px;
    margin-left: -40px;
  }

  .hero-card--6 { --fan-tx: -72px; --fan-rot: -18deg; }
  .hero-card--q { --fan-tx: 72px; --fan-rot: 18deg; }

  .hero-logo:hover .hero-card--6 { transform: translate3d(-102px, -14px, 42px) rotate(-28deg); }
  .hero-logo:hover .hero-card--7 { transform: translate3d(0, -28px, 66px) scale(1.05); }
  .hero-logo:hover .hero-card--q { transform: translate3d(102px, -14px, 42px) rotate(28deg); }

  .card-center { font-size: 38px; }
}

@media (prefers-reduced-motion: reduce) {
  .hero-logo__rotor,
  .hero-logo__halo,
  .hero-card__float,
  .tile-shine,
  .card-sheen {
    animation: none;
  }

  .hero-logo__rotor {
    transform: rotateX(-5deg) rotateY(-14deg);
  }

  .hero-logo:hover .hero-card--6,
  .hero-logo:hover .hero-card--7,
  .hero-logo:hover .hero-card--q,
  .hero-logo:hover .tile-shell {
    transform: none;
  }

  .hero-logo:hover .hero-card--6 { transform: translate3d(var(--fan-tx), var(--fan-ty), 4px) rotate(var(--fan-rot)); }
  .hero-logo:hover .hero-card--7 { transform: translate3d(var(--fan-tx), var(--fan-ty), 22px) rotate(var(--fan-rot)); }
  .hero-logo:hover .hero-card--q { transform: translate3d(var(--fan-tx), var(--fan-ty), 4px) rotate(var(--fan-rot)); }

  .hover-burst,
  .tile-shine,
  .card-sheen {
    display: none;
  }
}
</style>
