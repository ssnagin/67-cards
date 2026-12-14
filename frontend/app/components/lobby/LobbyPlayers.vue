<script setup lang="ts">
import type { LobbyPlayer } from '~/utils/apiEndpoints'
defineProps<{ players: LobbyPlayer[] }>()
</script>

<template>
  <section aria-labelledby="players-title" class="rounded-control bg-surface p-5">
    <h2 id="players-title" class="text-xl font-semibold">Игроки · {{ players.length }}</h2>
    <p v-if="!players.length" class="mt-3 text-muted">Пока никто не присоединился.</p>
    <ul v-else class="mt-3 space-y-2"><li v-for="player in players" :key="player.id" class="break-words rounded-control bg-raised px-4 py-3">{{ player.name }}</li></ul>
  </section>
</template>
