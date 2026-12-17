<script setup lang="ts">
import { avatarTone, avatarUrl } from '~/utils/avatars'

// Аватар игрока: показывается везде, где есть имя или объект игрока.
// Для старых сессий без поля avatar стабильно подбирает аватар по имени/ID.
const props = withDefaults(defineProps<{
  avatar?: string | null
  name?: string | null
  size?: 'xs' | 'sm' | 'md' | 'lg' | 'xl'
  highlight?: boolean
  ring?: boolean
}>(), { avatar: null, name: '', size: 'md', highlight: false, ring: true })

const src = computed(() => avatarUrl(props.avatar, props.name))
const tone = computed(() => avatarTone(props.avatar, props.name))
const label = computed(() => props.name ? `Аватар игрока ${props.name}` : 'Аватар игрока')
</script>

<template>
  <span
    class="player-avatar"
    :class="[`player-avatar--${size}`, { 'player-avatar--ring': ring, 'player-avatar--highlight': highlight }]"
    :style="{ '--avatar-tone': tone }"
    role="img"
    :aria-label="label"
  >
    <img :src="src" alt="" draggable="false" loading="lazy">
  </span>
</template>

<style scoped>
.player-avatar {
  position: relative;
  display: inline-grid;
  flex: 0 0 auto;
  place-items: center;
  overflow: hidden;
  border-radius: 999px;
  background: #fff9f0;
  line-height: 0;
  transition: transform 180ms cubic-bezier(0.34, 1.56, 0.64, 1), box-shadow 180ms ease;
}

.player-avatar--ring {
  box-shadow:
    0 0 0 2px var(--avatar-tone, #D95F3E),
    0 3px 8px -3px rgba(28, 77, 113, 0.45);
}

.player-avatar--highlight {
  animation: avatar-glow 2.4s ease-in-out infinite;
}

.player-avatar img {
  width: 100%;
  height: 100%;
  object-fit: cover;
  display: block;
}

.player-avatar--xs { width: 1.5rem; height: 1.5rem; }
.player-avatar--sm { width: 2rem; height: 2rem; }
.player-avatar--md { width: 2.5rem; height: 2.5rem; }
.player-avatar--lg { width: 3.25rem; height: 3.25rem; }
.player-avatar--xl { width: 4.25rem; height: 4.25rem; }

.player-avatar:hover {
  transform: scale(1.08) rotate(-4deg);
}

@keyframes avatar-glow {
  0%, 100% {
    box-shadow:
      0 0 0 2px var(--avatar-tone, #D95F3E),
      0 0 0 0 rgba(217, 95, 62, 0.35),
      0 3px 8px -3px rgba(28, 77, 113, 0.45);
  }
  50% {
    box-shadow:
      0 0 0 3px var(--avatar-tone, #D95F3E),
      0 0 0 6px rgba(217, 95, 62, 0.12),
      0 4px 12px -3px rgba(28, 77, 113, 0.5);
  }
}

@media (prefers-reduced-motion: reduce) {
  .player-avatar,
  .player-avatar--highlight {
    animation: none;
    transition: none;
  }

  .player-avatar:hover {
    transform: none;
  }
}
</style>
