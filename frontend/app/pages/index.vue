<script setup lang="ts">
import AppIcon from '~/components/base/AppIcon.vue'
import AppHeader from '~/components/workspace/AppHeader.vue'
import CollectionRow from '~/components/workspace/CollectionRow.vue'
import useAppAuth from '~/composables/auth/useAppAuth'
import { useGameDrafts } from '~/composables/content/useGameDrafts'
import { formatEditedAt } from '~/utils/format'
import { useWorkspace } from '~/composables/content/useWorkspace'
import { useOpenLobby } from '~/composables/content/useOpenLobby'
import { collectionTemplates } from '~/utils/content/templates'
import auth from '~/middleware/auth/auth'
import type { Deck } from '~/types/content/deck'
import { useApi } from '~/composables/api/useApi'
import { apiEndpoints, type ActiveLobby } from '~/utils/apiEndpoints'

definePageMeta({
  layout: 'default',
  middleware: auth,
})
useHead({ title: '67 Cards — Рабочее пространство' })

const { user } = useAppAuth()
const { collections, pending, error, refresh, createDeck, hasMore, loadingMore, loadMore, loadMoreError } = useWorkspace()
const { drafts, legacy, legacyRaw, error: gamesError, pending: gamesPending, create: createGame, refresh: refreshGames } = useGameDrafts()
const gamesLimit = ref(10)
const api = useApi()
const activeLobbies = ref<ActiveLobby[]>([])
const openLobbyWithConfirmation = useOpenLobby()
const lobbyError = ref('')
const lobbyLoading = ref(true)
const openingGame = ref('')
const deletingGame = ref('')
const confirmDeleteGame = ref<{ id: string; title: string } | null>(null)
async function deleteGame() {
  if (!confirmDeleteGame.value || deletingGame.value) return
  const game = confirmDeleteGame.value
  deletingGame.value = game.id
  try { await api.request(apiEndpoints.events.delete(game.id)); confirmDeleteGame.value = null; await Promise.all([refreshGames(), refreshLobbies()]); showNotice(`Игра «${game.title}» удалена.`) }
  catch (failure) { lobbyError.value = (failure as { data?: { message?: string } }).data?.message || 'Не удалось удалить игру.' }
  finally { deletingGame.value = '' }
}
async function refreshLobbies() {
  lobbyLoading.value = true
  try { activeLobbies.value = await api.request(apiEndpoints.sessions.active); lobbyError.value = '' }
  catch { lobbyError.value = 'Не удалось проверить активные лобби. Проверьте соединение и повторите.' }
  finally { lobbyLoading.value = false }
}
async function playGame(id: string) {
  if (openingGame.value) return
  openingGame.value = id
  lobbyError.value = ''
  try { const lobby = await openLobbyWithConfirmation(id); if (lobby) await navigateTo(`/sessions/${lobby.id}`) }
  catch (failure) {
    lobbyError.value = (failure as { data?: { message?: string } }).data?.message || 'Не удалось открыть лобби. Повторите попытку.'
    await refreshLobbiesAfterFailure()
  } finally { openingGame.value = '' }
}
async function refreshLobbiesAfterFailure() {
  try { activeLobbies.value = await api.request(apiEndpoints.sessions.active) } catch { /* Preserve the original error. */ }
}

const recentItems = computed(() => [
  ...collections.value.map(deck => ({
    title: deck.title,
    updatedAt: deck.updatedAt,
    kind: 'Коллекция',
    to: `/decks/${deck.id}`,
  })),
  ...drafts.value.map(game => ({
    title: game.title,
    updatedAt: game.updatedAt,
    kind: 'Игра',
    to: `/games/${game.id}`,
  })),
]
  .map(item => ({ ...item, timestamp: Date.parse(item.updatedAt) }))
  .filter(item => Number.isFinite(item.timestamp))
  .sort((a, b) => b.timestamp - a.timestamp || a.to.localeCompare(b.to))
  .slice(0, 3))

async function openGameEditor() {
  const draft = await createGame()
  if (draft) await navigateTo(`/games/${draft.id}`)
}
const collectionNotice = ref('')
let noticeTimer: ReturnType<typeof setTimeout> | undefined
function showNotice(message: string) {
  collectionNotice.value = message
  clearTimeout(noticeTimer)
  noticeTimer = setTimeout(() => { collectionNotice.value = '' }, 5000)
}
onBeforeUnmount(() => clearTimeout(noticeTimer))

function collectionUpdated(deck: Deck) {
  collections.value = collections.value.map(item => item.id === deck.id ? deck : item)
  showNotice(`Коллекция «${deck.title}» переименована.`)
}

function collectionDeleted(id: string) {
  const deck = collections.value.find(item => item.id === id)
  collections.value = collections.value.filter(item => item.id !== id)
  showNotice(`Коллекция «${deck?.title ?? ''}» удалена.`)
  void refresh()
}

// --- Создание коллекции ---
const creating = ref(false)
const titleInput = ref<HTMLInputElement | null>(null)
const newTitle = ref('')
const newMode = ref<'normal' | 'game'>('normal')
const newGameMode = ref<'QUIZ' | 'JEOPARDY'>('QUIZ')
const newDescription = ref('')
const newTemplate = ref('')
const savingDeck = ref(false)
const deckError = ref('')
watch(newMode, () => { newTemplate.value = '' })

async function openCreate() {
  creating.value = true
  newTitle.value = ''
  newMode.value = 'normal'
  newGameMode.value = 'QUIZ'
  newDescription.value = ''
  newTemplate.value = ''
  deckError.value = ''
  await nextTick()
  titleInput.value?.focus()
}

function cancelCreate() {
  creating.value = false
  newTitle.value = ''
  newMode.value = 'normal'
  newDescription.value = ''
  newTemplate.value = ''
  deckError.value = ''
}

function selectTemplateTitle(title: string) {
  if (!newTitle.value.trim() || collectionTemplates.some(template => template.title === newTitle.value)) newTitle.value = title
}

async function submitDeck() {
  const title = newTitle.value.trim()
  if (!title) {
    deckError.value = 'Укажите название коллекции.'
    return
  }
  savingDeck.value = true
  deckError.value = ''
  try {
    const deck = await createDeck({
      title,
      description: newDescription.value.trim(),
      isPublic: false,
      type: newMode.value === 'game' ? newGameMode.value : 'NORMAL',
    })
    const template = collectionTemplates.find(item => item.id === newTemplate.value && item.mode === newMode.value)
    if (template) {
      try { await api.request(apiEndpoints.cards(deck.id).createBatch, { body: { cards: template.cards } }) }
      catch {
        creating.value = false
        collectionNotice.value = 'Коллекция создана, но заполнить её не удалось. Откройте её и проверьте карточки.'
        return
      }
    }
    creating.value = false
    newTitle.value = ''
    newDescription.value = ''
  } catch {
    deckError.value = 'Не удалось создать коллекцию.'
  } finally {
    savingDeck.value = false
  }
}

onMounted(() => { void refresh(); void refreshLobbies() })
</script>

<template>
  <div class="min-h-dvh">
    <AppHeader variant="workspace" hide-collections />

    <!-- Приветствие + декоративная обложка (свечение и стопка карточек) -->
    <section class="relative mx-auto max-w-[1312px] overflow-hidden px-4 pt-6 sm:px-8 lg:px-16" aria-label="Рабочее пространство">
      <div class="relative min-h-[152px]">
        <!-- декоративные свечения -->
        <div class="pointer-events-none absolute -top-[220px] left-[747px] h-[520px] w-[760px] rounded-full bg-blue opacity-20 blur-3xl" aria-hidden="true" />
        <div class="pointer-events-none absolute -top-[40px] left-[1007px] h-[360px] w-[405px] rounded-full bg-magenta opacity-20 blur-3xl" aria-hidden="true" />
        <!-- стопка карточек на обложке -->
        <div class="pointer-events-none absolute right-0 top-0 hidden h-[124px] w-[88px] lg:block" aria-hidden="true">
          <div class="absolute right-0 top-0 h-[124px] w-[88px] rounded-control bg-blue" />
          <div class="absolute right-4 top-4 h-[124px] w-[88px] rounded-control bg-brand-primary" />
          <span class="absolute right-8 top-16 grid h-6 w-6 place-items-center text-content"><AppIcon name="cards" :size="24" /></span>
        </div>

        <h1 class="text-3xl font-semibold sm:text-[48px] sm:leading-[61px] text-content">Рабочее пространство</h1>
        <p class="mt-2 text-[17px] text-muted">
          С возвращением, {{ user?.username ?? 'пользователь' }}.
        </p>
      </div>
    </section>

    <main class="mx-auto max-w-[1312px] px-4 pb-16 sm:px-8 lg:px-16">
      <section class="mt-4" aria-label="Активные лобби">
        <p v-if="lobbyLoading" role="status" class="text-muted">Проверяем активное лобби…</p>
        <div v-for="lobby in activeLobbies" :key="lobby.id" class="mb-3 flex flex-wrap items-center justify-between gap-3 rounded-control border border-divider bg-surface p-4">
          <div class="min-w-0"><p class="font-semibold">Активное лобби: <span class="break-words">{{ lobby.title }}</span></p><p class="text-sm text-muted">Код: {{ lobby.code }} · Игроков: {{ lobby.playerCount }}/30</p></div>
          <NuxtLink :to="`/sessions/${lobby.id}`" class="inline-flex min-h-11 items-center rounded-control bg-brand-primary px-4 font-semibold focus-visible:outline focus-visible:outline-2 focus-visible:outline-focus">Вернуться в лобби</NuxtLink>
        </div>
        <p v-if="lobbyError" role="alert" class="text-danger">{{ lobbyError }} <button type="button" class="min-h-11 text-link underline" @click="refreshLobbies">Обновить лобби</button></p>
      </section>
      <!-- Недавно отредактированные -->
      <section class="mt-8" aria-labelledby="recent-heading">
        <h2 id="recent-heading" class="text-[26px] font-semibold leading-[33px] text-content">Недавно отредактированные</h2>

        <!-- Загрузка -->
        <div v-if="pending" class="mt-4 grid gap-4 sm:grid-cols-3" role="status" aria-label="Загрузка">
          <div v-for="i in 3" :key="i" class="h-24 rounded-control bg-surface motion-safe:animate-pulse" />
        </div>
        <template v-else>
          <div v-if="error || gamesError" class="mt-4 text-sm">
            <p class="text-danger" role="status">{{ [error, gamesError].filter(Boolean).join(' ') }}</p>
            <button v-if="error" type="button" class="min-h-11 rounded-control text-link underline focus-visible:outline focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-focus" @click="refresh">
              Повторить загрузку коллекций
            </button>
          </div>
          <ul v-if="recentItems.length" class="mt-4 grid gap-4 sm:grid-cols-3">
            <li v-for="item in recentItems" :key="item.to" class="min-w-0">
              <NuxtLink :to="item.to" class="block h-full rounded-control border border-divider bg-surface p-4 hover:bg-raised focus-visible:outline focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-focus">
                <p class="text-sm text-muted">{{ item.kind }}</p>
                <p class="mt-1 break-words font-medium text-link">{{ item.title }}</p>
                <time :datetime="item.updatedAt" class="mt-1 block text-sm text-muted">{{ formatEditedAt(item.updatedAt) }}</time>
              </NuxtLink>
            </li>
          </ul>
          <p v-else-if="!error && !gamesError" class="mt-4 rounded-control border border-dashed border-divider p-4 text-center text-[15px] text-muted">
            Здесь появятся коллекции и игры, которые вы создадите или измените.
          </p>
        </template>
      </section>

      <section class="mt-8" aria-labelledby="workspace-items">
        <h2 id="workspace-items" class="sr-only">Игры и коллекции</h2>
        <!-- Форма создания коллекции -->
        <form v-if="creating" class="mt-4 rounded-control bg-surface p-6" @submit.prevent="submitDeck">
          <label for="new-deck-title" class="mb-2 block text-[14px] font-medium text-content">Название</label>
          <input
            id="new-deck-title"
            ref="titleInput"
            v-model="newTitle"
            type="text"
            maxlength="200"
            class="mb-5 min-h-12 w-full rounded-control border border-divider bg-canvas px-3.5 py-3 text-[15px] leading-5 text-content placeholder:text-muted focus-visible:outline focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-focus"
            placeholder="Например, История Санкт-Петербурга"
            :disabled="savingDeck"
          >
          <label for="new-deck-description" class="mb-2 block text-[14px] font-medium text-content">Описание</label>
          <textarea
            id="new-deck-description"
            v-model="newDescription"
            rows="2"
            maxlength="2000"
            class="mb-5 min-h-12 w-full resize-y rounded-control border border-divider bg-canvas px-3.5 py-3 text-[15px] leading-5 text-content placeholder:text-muted focus-visible:outline focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-focus"
            placeholder="Необязательно"
            :disabled="savingDeck"
          />
          <label for="new-deck-mode" class="mb-2 block text-sm font-medium text-content">Режим коллекции</label>
          <select id="new-deck-mode" v-model="newMode" :disabled="savingDeck" class="mb-5 min-h-12 w-full rounded-control border border-divider bg-canvas px-3 text-content focus-visible:outline focus-visible:outline-2 focus-visible:outline-focus">
            <option value="normal">Обычный</option>
            <option value="game">Игра</option>
          </select>
          <template v-if="newMode === 'game'">
            <label for="new-game-mode" class="mb-2 block text-sm font-medium">Игровой режим</label>
            <select id="new-game-mode" v-model="newGameMode" :disabled="savingDeck" class="mb-5 min-h-12 w-full rounded-control border border-divider bg-canvas px-3 text-content focus-visible:outline focus-visible:outline-2 focus-visible:outline-focus">
              <option value="QUIZ">Викторина</option>
              <option value="JEOPARDY">Своя игра</option>
            </select>
          </template>
          <fieldset class="mb-5">
            <legend class="mb-2 text-sm font-medium">Шаблон карточек</legend>
            <div class="grid gap-2 sm:grid-cols-2">
              <label v-for="template in collectionTemplates.filter(item => item.mode === newMode)" :key="template.id" class="flex min-h-11 cursor-pointer items-center gap-2 rounded-control border border-divider bg-raised p-3">
                <input v-model="newTemplate" type="radio" :value="template.id" :disabled="savingDeck" @change="selectTemplateTitle(template.title)">
                <span class="min-w-0"><span class="block font-medium">{{ template.title }}</span><span class="mt-1 block text-sm text-muted">{{ template.cards[0]?.front?.blocks[0]?.content }}</span><span class="block text-sm text-muted">Ответ — {{ template.cards[0]?.back?.blocks[0]?.content }}</span></span>
              </label>
            </div>
            <label class="mt-2 flex min-h-11 items-center gap-2 text-sm text-muted"><input v-model="newTemplate" type="radio" value="" :disabled="savingDeck"> Пустая коллекция</label>
          </fieldset>
          <p v-if="deckError" class="mb-4 text-[14px] text-danger" role="alert"><span aria-hidden="true">⚠ </span>{{ deckError }}</p>
          <div class="flex items-center gap-3">
            <button
              type="submit"
              class="inline-flex min-h-11 items-center gap-2 rounded-control bg-brand-primary px-5 py-2.5 text-[15px] font-semibold text-content hover:bg-brand-primary-hover focus-visible:outline focus-visible:outline-2 focus-visible:outline-offset-4 focus-visible:outline-focus disabled:cursor-wait disabled:opacity-60"
              :disabled="savingDeck || !newTitle.trim()"
            >
              {{ savingDeck ? 'Создаём…' : 'Создать' }}
            </button>
            <button
              type="button"
              class="min-h-11 rounded-control px-4 py-2.5 text-[15px] font-medium text-muted hover:text-content focus-visible:outline focus-visible:outline-2 focus-visible:outline-offset-4 focus-visible:outline-focus"
              :disabled="savingDeck"
              @click="cancelCreate"
            >
              Отмена
            </button>
          </div>
        </form>

        <div v-if="collectionNotice" class="fixed bottom-6 right-6 z-50 max-w-sm rounded-control border border-divider bg-raised p-4 text-content shadow-lg" role="status">{{ collectionNotice }}</div>
        <table class="mt-4 w-full table-fixed rounded-control bg-surface text-left text-sm">
          <caption class="sr-only">Игры и коллекции рабочего пространства</caption>
          <thead class="text-muted">
            <tr>
              <th scope="col" class="px-3 py-3 font-medium sm:px-4">Название</th>
              <th scope="col" class="hidden w-40 px-3 font-medium sm:table-cell">Изменено</th>
              <th scope="col" class="hidden w-36 px-3 font-medium md:table-cell">Владелец</th>
              <th scope="col" class="w-24 sm:w-32"><span class="sr-only">Действия</span></th>
            </tr>
          </thead>
          <tbody>
            <tr class="border-t border-divider bg-raised">
              <th colspan="4" scope="rowgroup" class="px-3 py-2 sm:px-4">
                <div class="flex flex-wrap items-center justify-between gap-2">
                  <span class="text-base">Мои игры</span>
                  <button type="button" class="inline-flex min-h-11 items-center gap-2 rounded-control bg-brand-primary px-3 font-semibold hover:bg-brand-primary-hover focus-visible:outline focus-visible:outline-2 focus-visible:outline-focus" :disabled="!user || gamesPending" @click="openGameEditor">
                    <AppIcon name="plus" :size="16" /> Создать игру
                  </button>
                </div>
              </th>
            </tr>
            <tr v-for="game in drafts.slice(0, gamesLimit)" :key="game.id" class="border-t border-divider/70">
              <td class="px-3 py-1.5 sm:px-4">
                <NuxtLink :to="`/games/${game.id}`" class="flex min-h-11 items-center gap-3 rounded-control font-medium hover:text-link focus-visible:outline focus-visible:outline-2 focus-visible:outline-focus">
                  <span class="grid h-8 w-8 shrink-0 place-items-center rounded-control bg-raised text-link"><AppIcon name="table" :size="16" /></span>
                  <span class="min-w-0 break-words">{{ game.title }}</span>
                </NuxtLink>
              </td>
              <td class="hidden px-3 text-muted sm:table-cell"><time :datetime="game.updatedAt">{{ formatEditedAt(game.updatedAt) }}</time></td>
              <td class="hidden break-words px-3 text-muted md:table-cell">{{ user?.username }}</td>
              <td class="px-2 text-right sm:px-4">
                <div class="inline-flex items-center whitespace-nowrap">
                <button type="button" :disabled="!!openingGame" :aria-label="`Открыть лобби игры «${game.title}»`" title="Открыть лобби" class="inline-grid h-11 w-11 place-items-center rounded-control text-link hover:bg-raised focus-visible:outline focus-visible:outline-2 focus-visible:outline-focus disabled:opacity-40" @click="playGame(game.id)"><AppIcon name="play" :size="16" /></button>
                <NuxtLink :to="`/games/${game.id}`" :aria-label="`Редактировать игру «${game.title}»`" class="inline-grid h-11 w-11 place-items-center rounded-control text-muted hover:bg-raised hover:text-link focus-visible:outline focus-visible:outline-2 focus-visible:outline-focus">
                  <AppIcon name="pen" :size="16" />
                </NuxtLink>
                <button type="button" :aria-label="`Удалить игру «${game.title}»`" title="Удалить игру" class="inline-grid h-11 w-11 place-items-center rounded-control text-danger hover:bg-raised focus-visible:outline focus-visible:outline-2 focus-visible:outline-focus" @click="confirmDeleteGame = { id: game.id, title: game.title }"><AppIcon name="trash" :size="16" /></button>
                </div>
                <div v-if="confirmDeleteGame?.id === game.id" role="group" aria-label="Подтверждение удаления игры" class="rounded-control border border-danger p-3 text-left"><p>Удалить игру «{{ game.title }}»? Её лобби и результаты также удалятся. Отменить удаление нельзя.</p><button class="mr-3 min-h-11 text-danger underline" :disabled="!!deletingGame" @click="deleteGame">Удалить</button><button class="min-h-11 text-link underline" :disabled="!!deletingGame" @click="confirmDeleteGame = null">Отмена</button></div>
              </td>
            </tr>
            <tr v-if="gamesPending"><td colspan="4" class="px-4 py-4 text-muted" role="status">Загружаем игры…</td></tr>
            <tr v-if="gamesError"><td colspan="4" class="px-4 py-2 text-danger"><span role="alert">{{ gamesError }}</span> <button type="button" class="min-h-11 text-link underline" @click="refreshGames">Повторить</button></td></tr>
            <tr v-if="lobbyError"><td colspan="4" class="px-4 py-2 text-danger">{{ lobbyError }}</td></tr>
            <tr v-if="!drafts.length && !legacy.length && !gamesPending && !gamesError"><td colspan="4" class="px-4 py-4 text-muted">Игр пока нет.</td></tr>
            <tr v-for="game in legacy" :key="`local-${game.id}`" class="border-t border-divider/70">
              <td colspan="4" class="px-4 py-2"><NuxtLink :to="{ path: `/games/${game.id}`, query: { local: '1' } }" class="inline-block min-h-11 py-3 text-link underline">{{ typeof game.title === 'string' ? game.title : 'Черновик с неверным названием' }} — локальный черновик</NuxtLink></td>
            </tr>
            <tr v-if="legacyRaw"><td colspan="4" class="px-4 py-2"><details><summary>Показать локальные данные с неверным форматом</summary><pre class="whitespace-pre-wrap break-all">{{ legacyRaw }}</pre></details></td></tr>
            <tr v-if="drafts.length > gamesLimit">
              <td colspan="4" class="border-t border-divider px-4 py-1">
                <button type="button" aria-label="Показать больше игр" class="min-h-11 rounded-control px-2 text-link hover:underline focus-visible:outline focus-visible:outline-2 focus-visible:outline-focus" @click="gamesLimit += 10">Показать больше</button>
              </td>
            </tr>
          </tbody>
          <tbody>
            <tr class="border-t border-divider bg-raised">
              <th colspan="4" scope="rowgroup" class="px-3 py-2 sm:px-4">
                <div class="flex flex-wrap items-center justify-between gap-2">
                  <span class="text-base">Мои коллекции</span>
                  <button v-if="!creating" type="button" class="inline-flex min-h-11 items-center gap-2 rounded-control bg-brand-primary px-3 font-semibold hover:bg-brand-primary-hover focus-visible:outline focus-visible:outline-2 focus-visible:outline-focus" @click="openCreate">
                    <AppIcon name="plus" :size="16" /> Создать коллекцию
                  </button>
                </div>
              </th>
            </tr>
            <CollectionRow v-for="deck in collections" :key="deck.id" :deck="deck" :owner="user?.username" @updated="collectionUpdated" @deleted="collectionDeleted" />
            <tr v-if="pending || (!collections.length && !error)">
              <td colspan="4" class="px-4 py-4 text-muted" role="status">{{ pending ? 'Загружаем коллекции…' : 'Коллекций пока нет.' }}</td>
            </tr>
            <tr v-if="error || loadMoreError">
              <td colspan="4" class="px-4 py-2 text-danger">
                <span role="alert">{{ error || loadMoreError }}</span>
                <button v-if="error" type="button" class="ml-2 min-h-11 text-link hover:underline" @click="refresh">Повторить</button>
              </td>
            </tr>
            <tr v-if="hasMore">
              <td colspan="4" class="border-t border-divider px-4 py-1">
                <button type="button" aria-label="Показать больше коллекций" class="min-h-11 rounded-control px-2 text-link hover:underline focus-visible:outline focus-visible:outline-2 focus-visible:outline-focus disabled:opacity-60" :disabled="pending || loadingMore" @click="loadMore">
                  {{ loadingMore ? 'Загружаем…' : 'Показать больше' }}
                </button>
              </td>
            </tr>
          </tbody>
        </table>
      </section>
    </main>
  </div>
</template>
