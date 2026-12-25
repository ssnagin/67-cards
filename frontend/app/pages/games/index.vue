<script setup lang="ts">
import AppHeader from '~/components/workspace/AppHeader.vue'
import AppIcon from '~/components/base/AppIcon.vue'
import PageHeader from '~/components/ui/PageHeader.vue'
import EmptyState from '~/components/ui/EmptyState.vue'
import InlineAlert from '~/components/ui/InlineAlert.vue'
import ErrorToast from '~/components/ui/ErrorToast.vue'
import StatusBadge from '~/components/ui/StatusBadge.vue'
import ConfirmInline from '~/components/ui/ConfirmInline.vue'
import useAppAuth from '~/composables/auth/useAppAuth'
import { useGameDrafts } from '~/composables/content/useGameDrafts'
import { useOpenLobby } from '~/composables/content/useOpenLobby'
import { formatEditedAt } from '~/utils/format'
import auth from '~/middleware/auth/auth'
import { useApi } from '~/composables/api/useApi'
import { apiEndpoints, type ActiveLobby } from '~/utils/apiEndpoints'
import type { GameDraft, GameStage } from '~/types/content/game'

definePageMeta({ layout: 'default', middleware: auth })
useHead({ title: '67 Cards — Мои игры' })

const { user } = useAppAuth()
const { drafts, legacy, legacyRaw, error: gamesError, pending: gamesPending, create: createGame, refresh: refreshGames } = useGameDrafts()
const api = useApi()
const openLobbyWithConfirmation = useOpenLobby()
const gamesLimit = ref(10)
const query = ref('')
const activeLobbies = ref<ActiveLobby[]>([])
const lobbyError = ref('')
let retryLobbyError: (() => Promise<void>) | undefined
const lobbyLoading = ref(true)
const openingGame = ref('')
const deletingGame = ref('')
const confirmDeleteGame = ref<{ id: string; title: string } | null>(null)
const notice = ref('')
let noticeTimer: ReturnType<typeof setTimeout> | undefined

const filteredGames = computed(() => {
  const q = query.value.trim().toLocaleLowerCase('ru')
  if (!q) return drafts.value
  return drafts.value.filter(game => game.title.toLocaleLowerCase('ru').includes(q)
    || stageBadges(game.stages).some(badge => badge.label.toLocaleLowerCase('ru').includes(q)))
})
const visibleGames = computed(() => filteredGames.value.slice(0, gamesLimit.value))
watch(query, () => { gamesLimit.value = 10 })

const stageTypes: Record<string, { label: string; tone: 'teal' | 'orange' | 'terracotta' | 'navy' | 'sage' }> = {
  QUIZ: { label: 'Викторина', tone: 'teal' },
  MARKET: { label: 'Рынок', tone: 'orange' },
  JEOPARDY: { label: 'Своя игра', tone: 'terracotta' },
  AUCTION: { label: 'Аукцион', tone: 'navy' },
  ROULETTE: { label: 'Рулетка', tone: 'sage' },
  CASE: { label: 'Кейс', tone: 'terracotta' },
}
function stageBadges(stages: GameStage[] | undefined) {
  return (stages ?? []).map(stage => stageTypes[stage.type] ?? { label: stage.type, tone: 'navy' as const })
}
function showNotice(message: string) {
  notice.value = message
  clearTimeout(noticeTimer)
  noticeTimer = setTimeout(() => { notice.value = '' }, 5000)
}
onBeforeUnmount(() => clearTimeout(noticeTimer))

async function refreshLobbies() {
  lobbyLoading.value = true
  lobbyError.value = ''
  try {
    activeLobbies.value = await api.request(apiEndpoints.sessions.active)
    lobbyError.value = ''
  } catch {
    lobbyError.value = 'Не удалось проверить активные лобби. Проверьте соединение и повторите.'
    retryLobbyError = refreshLobbies
  } finally {
    lobbyLoading.value = false
  }
}
async function refreshLobbiesAfterFailure() {
  try { activeLobbies.value = await api.request(apiEndpoints.sessions.active) } catch { /* Сохраняем исходную ошибку. */ }
}

async function openGameEditor() {
  if (gamesPending.value) return
  const draft: GameDraft | undefined = await createGame()
  if (draft) await navigateTo(`/games/${draft.id}`)
}

async function playGame(id: string) {
  if (openingGame.value) return
  openingGame.value = id
  lobbyError.value = ''
  try {
    const lobby = await openLobbyWithConfirmation(id)
    if (lobby) await navigateTo(`/sessions/${lobby.id}`)
  } catch (failure) {
    lobbyError.value = (failure as { data?: { message?: string } }).data?.message || 'Не удалось открыть лобби. Повторите попытку.'
    retryLobbyError = () => playGame(id)
    await refreshLobbiesAfterFailure()
  } finally {
    openingGame.value = ''
  }
}

async function deleteGame() {
  if (!confirmDeleteGame.value || deletingGame.value) return
  const game = confirmDeleteGame.value
  deletingGame.value = game.id
  lobbyError.value = ''
  try {
    await api.request(apiEndpoints.events.delete(game.id))
    confirmDeleteGame.value = null
    await Promise.all([refreshGames(), refreshLobbies()])
    showNotice(`Игра «${game.title}» удалена.`)
  } catch (failure) {
    lobbyError.value = (failure as { data?: { message?: string } }).data?.message || 'Не удалось удалить игру.'
    retryLobbyError = deleteGame
  } finally {
    deletingGame.value = ''
  }
}

onMounted(() => { void refreshLobbies() })
</script>

<template>
  <div class="min-h-dvh">
    <AppHeader />
    <ErrorToast :message="lobbyError" :retryable="!!retryLobbyError" :busy="!!openingGame || !!deletingGame || lobbyLoading" @retry="retryLobbyError?.()" />

    <main class="mx-auto w-full max-w-[1312px] px-4 pb-20 pt-8 sm:px-8 lg:px-16">
      <PageHeader
        title="Мои игры"
      >
        <template #actions>
          <button type="button" class="btn-primary !px-3" :disabled="!user || gamesPending" :aria-label="gamesPending ? 'Создаём…' : 'Создать игру'" :title="gamesPending ? 'Создаём…' : 'Создать игру'" @click="openGameEditor">
            <AppIcon name="plus" :size="16" />
          </button>
        </template>
      </PageHeader>

      <!-- Активные лобби -->
      <section class="mt-8" aria-label="Активные лобби">
        <div v-if="lobbyLoading" class="flex flex-wrap items-center gap-3 rounded-card border-2 border-dashed border-divider bg-surface/60 p-4 text-sm text-muted" role="status">
          <span class="skeleton h-5 w-5 !rounded-full" /> Проверяем активное лобби…
        </div>
        <div v-else-if="activeLobbies.length" class="grid gap-3">
          <div v-for="lobby in activeLobbies" :key="lobby.id" class="relative flex flex-wrap items-center justify-between gap-4 overflow-hidden rounded-card border-2 border-terracotta-300 bg-gradient-to-r from-peach-100 via-surface to-surface p-5 shadow-retro">
            <span class="pointer-events-none absolute -right-6 -top-6 h-28 w-28 rotate-12 rounded-2xl border-4 border-terracotta-200/60" aria-hidden="true" />
            <div class="min-w-0">
              <p class="eyebrow !text-terracotta-700">Идёт набор игроков</p>
              <p class="mt-1 break-words text-lg font-bold sm:text-xl">Активное лобби: {{ lobby.title }}</p>
              <p class="mt-2 flex flex-wrap items-center gap-x-4 gap-y-1 text-sm text-muted">
                <span class="inline-flex items-center gap-1.5 font-display text-xl tracking-[0.12em] text-navy-700">{{ lobby.code }}</span>
                <span>Игроков: <strong class="text-content">{{ lobby.playerCount }}/30</strong></span>
              </p>
            </div>
            <NuxtLink :to="`/sessions/${lobby.id}`" class="btn-primary relative z-10 !px-3" aria-label="Вернуться в лобби" title="Вернуться в лобби">
              <AppIcon name="arrow-left" :size="15" />
            </NuxtLink>
          </div>
        </div>
      </section>

      <div v-if="notice" class="mt-4 rounded-control border-2 border-sage-400 bg-sage-50 px-4 py-3 text-sm font-semibold text-sage-800" role="status">{{ notice }}</div>

      <!-- Сценарии -->
      <section class="mt-10" aria-labelledby="games-heading">
        <div class="flex flex-wrap items-end justify-between gap-2">
          <h2 id="games-heading" class="heading-display text-2xl">Сценарии</h2>
          <p v-if="!gamesPending && !gamesError" class="text-sm font-semibold text-muted">{{ filteredGames.length }} {{ filteredGames.length === 1 ? 'игра' : (filteredGames.length >= 2 && filteredGames.length <= 4) ? 'игры' : 'игр' }}</p>
        </div>

        <div v-if="!gamesPending && !gamesError && drafts.length" class="mt-4 flex flex-wrap items-center gap-3">
          <label class="relative min-w-0 flex-1 basis-64">
            <span class="sr-only">Поиск по играм</span>
            <AppIcon name="eye" :size="16" class="pointer-events-none absolute left-3.5 top-1/2 -translate-y-1/2 text-muted" />
            <input v-model="query" type="search" class="retro-field !pl-10" placeholder="Поиск по играм">
          </label>
        </div>

        <div v-if="gamesPending" class="mt-4 grid gap-4 lg:grid-cols-2" role="status" aria-label="Загрузка игр">
          <div v-for="i in 4" :key="i" class="retro-card p-5">
            <div class="skeleton h-6 w-1/2" />
            <div class="mt-3 flex gap-2"><div class="skeleton h-7 w-24 !rounded-full" /><div class="skeleton h-7 w-20 !rounded-full" /></div>
            <div class="skeleton mt-5 h-11 w-full" />
          </div>
        </div>

        <InlineAlert v-else-if="gamesError" tone="error" class="mt-4" title="Не удалось загрузить игры">
          {{ gamesError }}
          <template #actions><button type="button" class="btn-secondary !min-h-9 !px-3 !py-1.5" @click="refreshGames">Повторить</button></template>
        </InlineAlert>

        <EmptyState
          v-else-if="!drafts.length && !legacy.length"
          class="mt-4"
          title="Игр пока нет"
          text="Создайте первую игру, добавьте этапы и настройте их. Когда сценарий готов, нажмите «Играть» — откроется лобби с кодом для игроков."
          icon="table"
        >
          <button type="button" class="btn-primary" :disabled="!user || gamesPending" @click="openGameEditor"><AppIcon name="plus" :size="16" /> Создать игру</button>
        </EmptyState>

        <EmptyState
          v-else-if="!filteredGames.length"
          class="mt-4"
          title="Ничего не нашлось"
          :text="`По запросу «${query.trim()}» игр нет. Попробуйте изменить запрос.`"
          icon="help"
        >
          <button type="button" class="btn-secondary" @click="query = ''">Сбросить поиск</button>
        </EmptyState>

        <ul v-else class="mt-4 grid gap-4 lg:grid-cols-2">
          <li v-for="game in visibleGames" :key="game.id" class="min-w-0 animate-fade-up">
            <article class="retro-card-hover workspace-tile group flex h-full flex-col p-5">
              <div class="flex items-start justify-between gap-3">
                <div class="min-w-0">
                  <NuxtLink :to="`/games/${game.id}`" class="inline-flex min-h-11 items-center gap-2.5 break-words text-[19px] font-bold leading-6 text-content transition-colors hover:text-brand-primary">
                    <span class="grid h-10 w-10 shrink-0 place-items-center rounded-xl border-2 border-orange-200 bg-orange-50 text-orange-700 transition-transform duration-200 group-hover:rotate-6" aria-hidden="true"><AppIcon name="table" :size="18" /></span>
                    <span class="min-w-0 break-words">{{ game.title }}</span>
                  </NuxtLink>
                </div>
                <StatusBadge v-if="game.publishedVersionId" tone="sage">Опубликована</StatusBadge>
              </div>

              <div class="mt-3 flex flex-wrap gap-1.5" aria-label="Этапы игры">
                <StatusBadge v-for="(badge, index) in stageBadges(game.stages)" :key="index" :tone="badge.tone">{{ index + 1 }} · {{ badge.label }}</StatusBadge>
                <span v-if="!game.stages?.length" class="text-sm italic text-muted">Этапы ещё не добавлены</span>
              </div>

              <p class="mt-3 inline-flex items-center gap-1.5 text-[13px] text-muted"><AppIcon name="clock" :size="14" /> Изменена {{ formatEditedAt(game.updatedAt) }}</p>

              <div v-if="confirmDeleteGame?.id === game.id" class="mt-4">
                <ConfirmInline
                  :title="`Удалить игру «${game.title}»?`"
                  text="Игра, её лобби и результаты будут удалены. Отменить удаление нельзя. Исходные коллекции карточек останутся на месте."
                  confirm-label="Удалить игру"
                  :busy="deletingGame === game.id"
                  @confirm="deleteGame"
                  @cancel="confirmDeleteGame = null"
                />
              </div>
              <div v-else class="mt-auto flex flex-wrap items-center gap-2 border-t-2 border-dashed border-divider pt-4">
                <button type="button" class="btn-primary !px-3" :disabled="!!openingGame" :aria-label="openingGame === game.id ? `Открываем лобби игры «${game.title}»…` : `Играть в игру «${game.title}»`" :title="openingGame === game.id ? 'Открываем…' : 'Играть'" @click="playGame(game.id)">
                  <AppIcon name="play" :size="15" />
                </button>
                <NuxtLink :to="`/games/${game.id}`" class="btn-secondary !px-3" :aria-label="`Редактировать игру «${game.title}»`" :title="`Редактировать игру «${game.title}»`">
                  <AppIcon name="pen" :size="15" />
                </NuxtLink>
                <button type="button" class="icon-btn hover:!border-danger/40 hover:!text-danger" :aria-label="`Удалить игру «${game.title}»`" :disabled="!!deletingGame" @click="confirmDeleteGame = { id: game.id, title: game.title }">
                  <AppIcon name="trash" :size="16" />
                </button>
              </div>
            </article>
          </li>
        </ul>

        <div v-if="filteredGames.length > gamesLimit" class="mt-6 flex justify-center">
          <button type="button" class="btn-secondary" @click="gamesLimit += 10">Показать больше игр</button>
        </div>
      </section>

      <!-- Локальные черновики -->
      <section v-if="legacy.length || legacyRaw" class="mt-10" aria-labelledby="local-drafts-heading">
        <div class="retro-panel">
          <div class="flex items-start gap-3">
            <span class="grid h-11 w-11 shrink-0 place-items-center rounded-xl border-2 border-orange-200 bg-orange-50 text-orange-700" aria-hidden="true"><AppIcon name="warning" :size="18" /></span>
            <div class="min-w-0">
              <h2 id="local-drafts-heading" class="heading-display text-xl">Локальные черновики</h2>
              <p class="mt-1 text-sm leading-6 text-muted">Эти игры сохранены только в этом браузере старой версией редактора. Откройте черновик и перенесите его на сервер — после подтверждения локальная запись удалится.</p>
            </div>
          </div>
          <ul v-if="legacy.length" class="mt-4 grid gap-2">
            <li v-for="game in legacy" :key="`local-${game.id}`">
              <NuxtLink :to="{ path: `/games/${game.id}`, query: { local: '1' } }" class="flex min-h-11 items-center justify-between gap-3 rounded-control border-2 border-divider bg-surface px-4 py-3 font-semibold text-content transition-all hover:-translate-y-0.5 hover:border-orange-300 hover:bg-orange-50 hover:shadow-retro-sm">
                <span class="min-w-0 break-words">{{ typeof game.title === 'string' ? game.title : 'Черновик с неверным названием' }}</span>
                <StatusBadge tone="orange">Локальный черновик</StatusBadge>
              </NuxtLink>
            </li>
          </ul>
          <details v-if="legacyRaw" class="mt-4">
            <summary class="min-h-11 cursor-pointer py-2 text-sm font-semibold text-link">Показать локальные данные с неверным форматом</summary>
            <pre class="mt-2 whitespace-pre-wrap break-all rounded-control bg-raised p-3 text-xs">{{ legacyRaw }}</pre>
          </details>
        </div>
      </section>
    </main>
  </div>
</template>
