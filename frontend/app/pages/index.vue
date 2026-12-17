<script setup lang="ts">
import AppIcon from '~/components/base/AppIcon.vue'
import Logo3D from '~/components/brand/Logo3D.vue'
import ConfettiField from '~/components/ui/ConfettiField.vue'
import useAppAuth from '~/composables/auth/useAppAuth'

definePageMeta({ layout: false })
useHead({ title: '67 Cards — Вход' })
const auth = useAppAuth()
// Players can open the entry screen even if account verification is unavailable.
try {
  await auth.ensureInitialized()
  if (auth.status.value === 'authenticated') await navigateTo('/cards', { replace: true })
} catch { /* The join screen reports connection problems when the player continues. */ }
</script>

<template>
  <div class="welcome-page">
    <div class="welcome-page__glow welcome-page__glow--one" aria-hidden="true" />
    <div class="welcome-page__glow welcome-page__glow--two" aria-hidden="true" />
    <div class="welcome-page__rings" aria-hidden="true" />

    <ConfettiField />

    <main class="welcome-page__content">
      <h1 class="sr-only">67 Cards — присоединиться к игре или войти в аккаунт</h1>

      <Logo3D class="welcome-page__logo" />

      <div class="welcome-actions">
        <NuxtLink to="/join" class="welcome-btn welcome-btn--primary">
          <span class="welcome-btn__label">Присоединиться к игре</span>
          <AppIcon name="arrow-right" :size="18" class="welcome-btn__icon" />
          <span class="welcome-btn__shine" aria-hidden="true" />
        </NuxtLink>
        <NuxtLink to="/auth/login" class="welcome-btn welcome-btn--secondary">
          <span class="welcome-btn__label">Войти в аккаунт</span>
          <AppIcon name="user" :size="17" class="welcome-btn__icon" />
          <span class="welcome-btn__shine" aria-hidden="true" />
        </NuxtLink>
      </div>
    </main>
  </div>
</template>

<style scoped>
.welcome-page {
  position: relative;
  display: grid;
  min-height: 100dvh;
  place-items: center;
  overflow: hidden;
  isolation: isolate;
  background:
    radial-gradient(circle at 50% 24%, #fff9f0 0%, #fbf1e2 42%, #f6e2c4 100%);
  padding: clamp(1.25rem, 4vh, 2.5rem) 1.25rem max(1.5rem, env(safe-area-inset-bottom));
  color: var(--color-text);
  font-family: 'Golos Text', 'Onest', sans-serif;
}

.welcome-page__glow {
  position: absolute;
  border-radius: 999px;
  filter: blur(10px);
  opacity: 0.55;
  pointer-events: none;
  z-index: -1;
}

.welcome-page__glow--one {
  top: -12%;
  left: -8%;
  width: 46vw;
  height: 46vw;
  max-width: 520px;
  max-height: 520px;
  background: radial-gradient(circle, rgba(252, 214, 166, 0.9), transparent 68%);
}

.welcome-page__glow--two {
  right: -10%;
  bottom: -18%;
  width: 52vw;
  height: 52vw;
  max-width: 560px;
  max-height: 560px;
  background: radial-gradient(circle, rgba(123, 170, 163, 0.45), transparent 68%);
}

.welcome-page__rings {
  position: absolute;
  top: 44%;
  left: 50%;
  width: min(86vw, 520px);
  aspect-ratio: 1;
  transform: translate(-50%, -50%);
  border-radius: 50%;
  border: 2px dashed rgba(223, 194, 156, 0.65);
  pointer-events: none;
  z-index: -1;
  animation: rings-turn 48s linear infinite;
}

.welcome-page__rings::before,
.welcome-page__rings::after {
  content: '';
  position: absolute;
  border-radius: 50%;
  border: 2px solid rgba(223, 194, 156, 0.4);
}

.welcome-page__rings::before { inset: 11%; }
.welcome-page__rings::after { inset: 24%; border-style: dashed; }

.welcome-page__content {
  position: relative;
  display: flex;
  width: 100%;
  max-width: 460px;
  flex-direction: column;
  align-items: center;
  padding-bottom: clamp(1rem, 7vh, 3.5rem);
}

.welcome-page__logo {
  margin-top: clamp(-1rem, -2vh, 0rem);
}

.welcome-actions {
  display: grid;
  width: min(100%, 380px);
  gap: 0.85rem;
  margin-top: clamp(0.75rem, 3vh, 1.75rem);
}

.welcome-btn {
  position: relative;
  display: inline-flex;
  min-height: 3.5rem;
  align-items: center;
  justify-content: center;
  gap: 0.6rem;
  overflow: hidden;
  border-radius: var(--radius-control);
  padding: 0.85rem 1.25rem;
  font-size: 16px;
  font-weight: 700;
  line-height: 1.25rem;
  text-decoration: none;
  transition:
    transform 180ms cubic-bezier(0.34, 1.56, 0.64, 1),
    box-shadow 180ms ease,
    background-color 180ms ease,
    border-color 180ms ease;
  will-change: transform;
}

.welcome-btn:focus-visible {
  outline: 3px solid var(--color-focus);
  outline-offset: 3px;
}

.welcome-btn__label {
  position: relative;
  z-index: 1;
}

.welcome-btn__icon {
  position: relative;
  z-index: 1;
  transition: transform 220ms cubic-bezier(0.34, 1.56, 0.64, 1);
}

.welcome-btn__shine {
  position: absolute;
  inset: -50% -80%;
  background: linear-gradient(100deg, transparent 40%, rgba(255, 255, 255, 0.55) 50%, transparent 60%);
  transform: translateX(-75%);
  transition: transform 650ms ease;
  pointer-events: none;
}

.welcome-btn--primary {
  border: 2px solid #85321f;
  background: linear-gradient(150deg, #d95f3e 0%, #b94b30 60%, #a03e26 100%);
  color: #fff9f0;
  box-shadow:
    0 5px 0 #85321f,
    0 16px 26px -14px rgba(133, 50, 31, 0.75),
    inset 0 1px 0 rgba(255, 255, 255, 0.28);
}

.welcome-btn--primary:hover {
  transform: translateY(-4px) rotate(-0.7deg) scale(1.015);
  box-shadow:
    0 9px 0 #85321f,
    0 22px 32px -14px rgba(133, 50, 31, 0.8),
    inset 0 1px 0 rgba(255, 255, 255, 0.34);
}

.welcome-btn--primary:active {
  transform: translateY(2px) scale(0.995);
  box-shadow:
    0 2px 0 #85321f,
    0 10px 16px -12px rgba(133, 50, 31, 0.7);
}

.welcome-btn--secondary {
  border: 2px solid #1c4d71;
  background: #fff9f0;
  color: #163d5b;
  box-shadow:
    0 5px 0 #1c4d71,
    0 14px 22px -14px rgba(28, 77, 113, 0.55);
}

.welcome-btn--secondary:hover {
  transform: translateY(-4px) rotate(0.7deg) scale(1.015);
  background: #fef1de;
  box-shadow:
    0 9px 0 #1c4d71,
    0 20px 28px -14px rgba(28, 77, 113, 0.6);
}

.welcome-btn--secondary:active {
  transform: translateY(2px) scale(0.995);
  box-shadow:
    0 2px 0 #1c4d71,
    0 8px 14px -12px rgba(28, 77, 113, 0.55);
}

.welcome-btn:hover .welcome-btn__shine,
.welcome-btn:focus-visible .welcome-btn__shine {
  transform: translateX(75%);
}

.welcome-btn--primary:hover .welcome-btn__icon {
  transform: translateX(5px);
}

.welcome-btn--secondary:hover .welcome-btn__icon {
  transform: translateY(-2px) rotate(-8deg) scale(1.12);
}

.welcome-btn:active .welcome-btn__icon {
  transform: scale(0.92);
}

@keyframes rings-turn {
  from { transform: translate(-50%, -50%) rotate(0deg); }
  to { transform: translate(-50%, -50%) rotate(360deg); }
}

@media (max-width: 420px) {
  .welcome-page {
    padding-top: 1.25rem;
  }

  .welcome-btn {
    min-height: 3.25rem;
    font-size: 15px;
  }
}

@media (prefers-reduced-motion: reduce) {
  .welcome-page__rings {
    animation: none;
  }

  .welcome-btn,
  .welcome-btn__icon,
  .welcome-btn__shine {
    transition: none;
  }

  .welcome-btn:hover,
  .welcome-btn:active {
    transform: none;
  }

  .welcome-btn__shine {
    display: none;
  }
}
</style>
