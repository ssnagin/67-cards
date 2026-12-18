<script setup lang="ts">
import AppIcon from '~/components/base/AppIcon.vue'
import EmptyState from '~/components/ui/EmptyState.vue'
import ConfirmInline from '~/components/ui/ConfirmInline.vue'
import PlayerAvatar from '~/components/ui/PlayerAvatar.vue'
import type { LobbyPlayer } from '~/utils/apiEndpoints'

const props = defineProps<{ players: LobbyPlayer[]; canRemove?: boolean; busy?: boolean }>()
const emit = defineEmits<{ remove: [player: LobbyPlayer] }>()

// Подтверждение удаления конкретного игрока (локальное состояние представления).
const confirmId = ref<string | null>(null)
const confirmingPlayer = computed(() => props.players.find(player => player.id === confirmId.value) ?? null)
function askRemove(player: LobbyPlayer) {
  confirmId.value = player.id
}
function cancelRemove() {
  confirmId.value = null
}
function confirmRemove() {
  const player = confirmingPlayer.value
  if (!player) { confirmId.value = null; return }
  emit('remove', player)
  confirmId.value = null
}
// Если игрок уже исчез из списка (например, после обновления), подтверждение закрывается.
watch(() => props.players, (list) => {
  if (confirmId.value && !list.some(player => player.id === confirmId.value)) confirmId.value = null
})
</script>

<template>
  <section class="retro-panel max-sm:text-center" aria-labelledby="players-title">
    <div class="flex flex-wrap items-center justify-between gap-3 max-sm:justify-center">
      <div class="flex min-w-0 items-center gap-3 max-sm:justify-center">
        <span
          class="grid h-11 w-11 shrink-0 place-items-center rounded-control border-2 border-divider bg-raised text-navy-700 shadow-retro-sm"
          aria-hidden="true"
        >
          <AppIcon name="users" :size="20" />
        </span>
        <div class="min-w-0">
          <p class="eyebrow">Участники</p>
          <h2 id="players-title" class="heading-display text-xl leading-tight">Игроки</h2>
        </div>
      </div>
      <span class="badge badge-navy">
        {{ players.length }} / 30
      </span>
    </div>

    <EmptyState
      v-if="!players.length"
      class="mt-4"
      icon="users"
      title="Пока никто не присоединился"
      text="Отправьте игрокам ссылку или продиктуйте код комнаты. Как только кто-то войдёт, он появится в этом списке."
    />

    <template v-else>
      <ConfirmInline
        v-if="confirmingPlayer && canRemove"
        class="mt-4"
        :title="`Удалить игрока «${confirmingPlayer.name}»?`"
        text="Игрок будет удалён из лобби и потеряет доступ к текущей сессии."
        confirm-label="Удалить игрока"
        :busy="busy"
        @confirm="confirmRemove"
        @cancel="cancelRemove"
      />

      <ul class="mt-4 grid gap-2.5 sm:grid-cols-2" aria-label="Список игроков">
        <li
          v-for="(player, index) in players"
          :key="player.id"
          class="flex min-h-[56px] items-center gap-3 rounded-control border-2 border-divider bg-canvas px-3 py-2 transition-colors duration-150 hover:border-navy-300 hover:bg-peach-100 max-sm:flex-col max-sm:justify-center max-sm:gap-2 max-sm:py-3 max-sm:text-center"
        >
          <span class="relative shrink-0">
            <PlayerAvatar :avatar="player.avatar" :name="player.name" size="md" />
            <span
              class="absolute -left-1.5 -top-1.5 grid h-5 w-5 place-items-center rounded-full border-2 border-surface bg-navy-600 font-display text-[10px] leading-none text-peach-100"
              aria-hidden="true"
            >{{ index + 1 }}</span>
          </span>
          <span class="min-w-0 break-words text-[15px] font-semibold leading-5 text-content sm:flex-1">{{ player.name }}</span>
          <button
            v-if="canRemove"
            type="button"
            class="btn-ghost shrink-0 !px-2.5 text-danger hover:bg-red-50 hover:text-danger active:bg-red-100"
            :disabled="busy"
            :aria-label="`Удалить игрока ${player.name}`"
            @click="askRemove(player)"
          >
            <AppIcon name="trash" :size="15" />
            <span class="hidden sm:inline">Удалить</span>
          </button>
        </li>
      </ul>
    </template>
  </section>
</template>
