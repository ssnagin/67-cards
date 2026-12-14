<script setup lang="ts">
import type { LobbyPlayer } from '~/utils/apiEndpoints'
defineProps<{ players: LobbyPlayer[]; canRemove?: boolean; busy?: boolean }>()
const emit = defineEmits<{ remove: [player: LobbyPlayer] }>()
</script>

<template>
  <section aria-labelledby="players-title" class="rounded-control bg-surface p-5">
    <h2 id="players-title" class="text-xl font-semibold">Игроки · {{ players.length }}</h2>
    <p v-if="!players.length" class="mt-3 text-muted">Пока никто не присоединился.</p>
    <ul v-else class="mt-3 space-y-2"><li v-for="player in players" :key="player.id" class="flex items-center justify-between gap-3 rounded-control bg-raised px-4 py-2"><span class="min-w-0 break-words">{{ player.name }}</span><button v-if="canRemove" type="button" :disabled="busy" :aria-label="`Удалить игрока ${player.name}`" class="min-h-11 shrink-0 text-danger underline disabled:opacity-50" @click="emit('remove', player)">Удалить</button></li></ul>
  </section>
</template>
