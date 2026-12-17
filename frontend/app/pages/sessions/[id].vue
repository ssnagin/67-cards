<script setup lang="ts">
import AppHeader from '~/components/workspace/AppHeader.vue'
import AppIcon from '~/components/base/AppIcon.vue'
import type { IconName } from '~/components/base/AppIcon.vue'
import PageHeader from '~/components/ui/PageHeader.vue'
import StatusBadge from '~/components/ui/StatusBadge.vue'
import InlineAlert from '~/components/ui/InlineAlert.vue'
import ConfirmInline from '~/components/ui/ConfirmInline.vue'
import LobbyPlayers from '~/components/lobby/LobbyPlayers.vue'
import AutoAdvanceSettings from '~/components/lobby/AutoAdvanceSettings.vue'
import GamePanel from '~/components/lobby/GamePanel.vue'
import InviteQr from '~/components/lobby/InviteQr.vue'
import { useInviteUrl } from '~/composables/lobby/useInviteUrl'
import { useApi } from '~/composables/api/useApi'
import { apiEndpoints } from '~/utils/apiEndpoints'
import type { HostLobbySession, LobbyPlayer, GameView } from '~/utils/apiEndpoints'
import auth from '~/middleware/auth/auth'

definePageMeta({ middleware: auth })
useHead({ title: '67 Cards — Лобби ведущего' })
const route = useRoute()
// The display is a nested Nuxt route; render it without the host controls.
const isDisplay = computed(() => route.path.replace(/\/+$/, '').endsWith('/display'))
const api = useApi()
const session = ref<HostLobbySession>()
const error = ref('')
const loading = ref(true)
const game = ref<GameView>()
const starting = ref(false)
const closing = ref(false)
const confirmClose = ref(false)
const removing = ref(false)
const notice = ref('')
const removalError = ref('')
const closeError = ref('')
let timer: ReturnType<typeof setTimeout> | undefined
let generation = 0
const inviteUrl = useInviteUrl(session)
const copyStatus = ref('')
async function copyInvite() {
  try {
    await navigator.clipboard.writeText(inviteUrl.value)
    copyStatus.value = 'Ссылка скопирована.'
  } catch {
    copyStatus.value = 'Не удалось скопировать ссылку. Выделите её и скопируйте вручную.'
  }
}
watch(inviteUrl, () => { copyStatus.value = '' })

// Презентационные подписи статуса лобби (не меняют логику опроса и команд).
type StatusTone = 'neutral' | 'terracotta' | 'teal' | 'sage' | 'orange' | 'navy' | 'danger'
const statusMeta = computed<{ label: string; tone: StatusTone; icon: IconName }>(() => {
  switch (session.value?.status) {
    case 'LOBBY': return { label: 'Ожидание игроков', tone: 'terracotta', icon: 'users' }
    case 'RUNNING': return { label: 'Игра идёт', tone: 'teal', icon: 'play' }
    case 'FINISHED': return { label: 'Игра завершена', tone: 'sage', icon: 'ranking' }
    case 'CLOSED': return { label: 'Лобби закрыто', tone: 'navy', icon: 'lock' }
    case 'EXPIRED': return { label: 'Срок действия истёк', tone: 'orange', icon: 'clock' }
    default: return { label: 'Лобби ведущего', tone: 'neutral', icon: 'users' }
  }
})
const pageSubtitle = computed(() => {
  if (loading.value && !session.value) return 'Загружаем данные лобби…'
  switch (session.value?.status) {
    case 'LOBBY': return 'Пригласите игроков: отправьте ссылку или продиктуйте код комнаты. Игру можно начать, когда в лобби войдёт хотя бы один игрок.'
    case 'RUNNING': return 'Игра идёт. Следите за текущим этапом и управляйте переходом между раундами.'
    case 'FINISHED': return 'Игра завершена. Итоговый рейтинг и результаты — ниже.'
    case 'CLOSED': return 'Сессия закрыта. Игроки больше не могут присоединиться, а приглашение не действует.'
    case 'EXPIRED': return 'Срок действия лобби истёк. Создайте новое лобби из игры, чтобы пригласить игроков снова.'
    default: return error.value ? 'Не удалось получить данные лобби. Проверьте соединение и повторите попытку.' : 'Подготовка лобби…'
  }
})
const closeActionLabel = computed(() => session.value?.status === 'RUNNING' ? 'Завершить сессию досрочно' : 'Закрыть лобби')

function pollInterval() {
  return session.value?.status === 'RUNNING' ? 1000 : 3000
}
async function poll() {
  const current = ++generation
  const id = String(route.params.id)
  try {
    // During play the game endpoint already carries the session status, so the lobby snapshot is skipped.
    if (session.value && (session.value.status === 'RUNNING' || session.value.status === 'FINISHED')) {
      const state = await api.request(apiEndpoints.sessions.game(id))
      if (current !== generation) return
      game.value = state
      session.value = { ...session.value, status: state.status }
    } else {
      const result = await api.request(apiEndpoints.sessions.get(id))
      if (current !== generation) return
      session.value = result
      if (result.status === 'RUNNING' || result.status === 'FINISHED') {
        const state = await api.request(apiEndpoints.sessions.game(id))
        if (current !== generation) return
        game.value = state
      } else game.value = undefined
    }
    error.value = ''
  } catch {
    if (current !== generation) return
    error.value = 'Не удалось обновить лобби. Проверьте соединение и права доступа; показанные данные могут устареть.'
  } finally {
    if (current === generation) { loading.value = false; if (session.value?.status !== 'CLOSED') timer = setTimeout(poll, pollInterval()) }
  }
}
async function startGame() {
  if (!session.value || starting.value) return
  starting.value = true
  const current = ++generation
  clearTimeout(timer)
  try {
    const result = await api.request(apiEndpoints.sessions.start(session.value.id))
    if (current !== generation) return
    game.value = result
    session.value = { ...session.value, status: result.status }
    error.value = ''
  } catch (failure) { if (current === generation) error.value = (failure as { data?: { message?: string } }).data?.message || 'Не удалось начать игру. Повторите попытку.' }
  finally { starting.value = false; if (current === generation) timer = setTimeout(poll, pollInterval()) }
}
function updateGame(state: GameView) {
  generation++
  clearTimeout(timer)
  game.value = state
  if (session.value) session.value = { ...session.value, status: state.status }
  timer = setTimeout(poll, pollInterval())
}
async function closeLobby() {
  if (!session.value || closing.value) return
  closing.value = true
  closeError.value = ''
  const current = ++generation
  clearTimeout(timer)
  try { const result = await api.request(apiEndpoints.sessions.close(session.value.id)); if (current === generation) { session.value = result; error.value = ''; confirmClose.value = false } }
  catch { if (current === generation) { closeError.value = 'Не удалось подтвердить закрытие. Повторите запрос или обновите страницу.'; void poll() } }
  finally { closing.value = false }
}
async function kickPlayer(player: LobbyPlayer) {
  if (!session.value || removing.value) return
  removing.value = true
  removalError.value = ''
  const current = ++generation
  clearTimeout(timer)
  try {
    const name = player.name
    const result = await api.request(apiEndpoints.sessions.kick(session.value.id, player.id))
    if (current !== generation) return
    session.value = result
    notice.value = `Игрок «${name}» удалён из лобби.`
    error.value = ''
  } catch { if (current === generation) removalError.value = 'Не удалось подтвердить удаление игрока. Повторите попытку.' }
  finally { removing.value = false; if (current === generation) void poll() }
}
onMounted(() => watch([() => route.params.id, isDisplay], ([, display]) => { generation++; clearTimeout(timer); session.value = undefined; game.value = undefined; loading.value = !display; if (!display) void poll() }, { immediate: true }))
onBeforeUnmount(() => { generation++; clearTimeout(timer) })
</script>

<template>
  <NuxtPage v-if="isDisplay" />
  <div v-else class="min-h-dvh">
    <AppHeader hide-collections />
    <main class="mx-auto w-full max-w-[1312px] px-4 pb-20 pt-4 sm:px-8 sm:pt-6 lg:px-16">
      <NuxtLink to="/games" class="btn-ghost -ml-2 sm:-ml-3">
        <AppIcon name="arrow-left" :size="15" />
        Мои игры
      </NuxtLink>

      <PageHeader class="mt-2" eyebrow="Лобби ведущего" title="Лобби ведущего" :subtitle="pageSubtitle">
        <template #actions>
          <NuxtLink
            v-if="session"
            :to="`/sessions/${session.id}/display`"
            target="_blank"
            rel="noopener"
            class="btn-secondary"
          >
            <AppIcon name="eye" :size="16" />
            Открыть общий экран
          </NuxtLink>
        </template>
      </PageHeader>

      <!-- Липкая строка статуса под шапкой на планшетах и десктопе -->
      <div
        v-if="session"
        class="z-30 mt-5 flex flex-wrap items-center gap-x-5 gap-y-2 rounded-control border-2 border-divider bg-surface px-4 py-2.5 shadow-retro-sm sm:sticky sm:top-[78px]"
        aria-label="Статус лобби"
      >
        <StatusBadge :tone="statusMeta.tone">
          <AppIcon :name="statusMeta.icon" :size="14" />
          {{ statusMeta.label }}
        </StatusBadge>
        <span class="inline-flex items-center gap-1.5 text-sm text-muted">
          Код:
          <strong class="font-display text-lg leading-none tracking-[0.12em] text-navy-700">{{ session.code }}</strong>
        </span>
        <span class="inline-flex items-center gap-1.5 text-sm text-muted">
          <AppIcon name="users" :size="15" />
          Игроки:
          <strong class="text-content">{{ session.players.length }}/30</strong>
        </span>
      </div>

      <div v-if="loading" class="retro-panel mt-6" role="status" aria-live="polite">
        <p class="eyebrow">Загружаем лобби…</p>
        <div class="mt-4 space-y-3" aria-hidden="true">
          <div class="skeleton h-12 w-2/3 max-w-xs" />
          <div class="skeleton h-5 w-full max-w-md" />
          <div class="skeleton h-5 w-1/2 max-w-xs" />
        </div>
      </div>

      <InlineAlert v-if="error" tone="error" title="Не удалось обновить лобби" class="mt-5">
        {{ error }}
        <template #actions>
          <button type="button" class="btn-secondary !px-3" @click="poll">Повторить</button>
        </template>
      </InlineAlert>
      <InlineAlert v-if="closeError" tone="error" title="Лобби не закрыто" class="mt-4">
        {{ closeError }}
      </InlineAlert>

      <template v-if="session">
        <InlineAlert v-if="notice" tone="success" class="mt-4">{{ notice }}</InlineAlert>
        <InlineAlert v-if="removalError" tone="error" class="mt-4">{{ removalError }}</InlineAlert>

        <!-- Ожидание игроков: код комнаты, приглашение и основные действия -->
        <template v-if="session.status === 'LOBBY'">
          <div class="mt-5 grid gap-5 lg:grid-cols-[minmax(0,1.15fr)_minmax(0,0.85fr)]">
            <section
              class="retro-panel relative overflow-hidden bg-[linear-gradient(135deg,var(--color-surface)_55%,var(--peach))]"
              aria-labelledby="room-code-title"
            >
              <span class="pointer-events-none absolute -right-8 -top-10 h-36 w-36 rotate-12 rounded-[2rem] border-4 border-terracotta-200/70" aria-hidden="true" />
              <span class="pointer-events-none absolute -bottom-12 right-16 h-24 w-24 -rotate-6 rounded-2xl border-4 border-teal-200/60" aria-hidden="true" />
              <div class="relative flex flex-wrap items-center justify-between gap-3">
                <p id="room-code-title" class="eyebrow">Код для входа</p>
                <StatusBadge tone="terracotta">
                  <AppIcon name="users" :size="14" />
                  Игроков: {{ session.players.length }}/30
                </StatusBadge>
              </div>
              <p class="relative mt-3 break-all font-display text-5xl leading-none tracking-[0.14em] text-navy-700 sm:text-6xl">
                {{ session.code }}
              </p>
              <div class="relative mt-6 rounded-control border-2 border-dashed border-divider bg-surface p-4">
                <p class="eyebrow">Ссылка для игроков</p>
                <div class="mt-3 flex flex-wrap items-start gap-4">
                  <div class="w-36 shrink-0 rounded-control border-2 border-divider bg-white p-1"><InviteQr :url="inviteUrl" /></div>
                  <div class="min-w-0 flex-1">
                    <a :href="inviteUrl" class="link block break-all text-sm leading-5">{{ inviteUrl }}</a>
                    <button type="button" class="btn-secondary mt-3 min-h-11" :disabled="!inviteUrl" @click="copyInvite">
                      <AppIcon name="link" :size="15" /> Скопировать ссылку
                    </button>
                    <p v-if="copyStatus" class="mt-2 text-sm text-muted" role="status">{{ copyStatus }}</p>
                  </div>
                </div>
                <p class="mt-3 text-sm leading-6 text-muted">Игроки могут отсканировать QR-код, открыть ссылку или ввести код игры.</p>
              </div>
            </section>

            <section class="retro-panel flex flex-col" aria-labelledby="lobby-controls-title">
              <h2 id="lobby-controls-title" class="heading-display text-xl">Управление лобби</h2>
              <div class="mt-4 grid gap-2.5">
                <button
                  type="button"
                  class="btn-primary min-h-12 w-full text-base"
                  :disabled="starting || !!error || session.players.length === 0"
                  @click="startGame"
                >
                  <AppIcon name="play" :size="16" />
                  {{ starting ? 'Запускаем…' : 'Начать игру' }}
                </button>
                <p v-if="session.players.length === 0" class="text-sm leading-5 text-muted">
                  Кнопка станет активной, когда в лобби войдёт хотя бы один игрок.
                </p>
                <p v-else-if="error" class="text-sm leading-5 text-muted">
                  Начало игры недоступно, пока связь с сервером не восстановится.
                </p>
              </div>
              <div class="mt-5 border-t-2 border-dashed border-divider pt-4">
                <p class="eyebrow !text-danger">Опасное действие</p>
                <button
                  v-if="!confirmClose"
                  type="button"
                  class="btn-danger mt-2 w-full"
                  @click="confirmClose = true"
                >
                  <AppIcon name="xmark" :size="15" />
                  {{ closeActionLabel }}
                </button>
                <ConfirmInline
                  v-else
                  class="mt-2"
                  title="Закрыть лобби?"
                  text="Все игроки потеряют доступ, а приглашение перестанет действовать. Отменить закрытие нельзя."
                  confirm-label="Да, закрыть лобби"
                  :busy="closing"
                  @confirm="closeLobby"
                  @cancel="confirmClose = false"
                />
              </div>
            </section>
          </div>

          <LobbyPlayers class="mt-6" :players="session.players" :can-remove="true" :busy="removing || closing" @remove="kickPlayer" />
        </template>

        <!-- Сессия закрыта или просрочена -->
        <section
          v-else-if="session.status === 'CLOSED' || session.status === 'EXPIRED'"
          class="retro-panel mt-5 flex flex-col items-start gap-4 sm:flex-row sm:items-center"
          aria-label="Состояние сессии"
        >
          <span
            class="grid h-14 w-14 shrink-0 place-items-center rounded-2xl border-2 border-divider bg-raised text-brand-primary shadow-retro-sm"
            aria-hidden="true"
          >
            <AppIcon :name="session.status === 'CLOSED' ? 'lock' : 'clock'" :size="26" />
          </span>
          <div class="min-w-0 flex-1" role="status">
            <h2 class="heading-display break-words text-xl">
              {{ session.status === 'CLOSED' ? 'Сессия закрыта ведущим.' : 'Срок действия лобби истёк.' }}
            </h2>
            <p class="mt-1.5 text-sm leading-6 text-muted">
              {{ session.status === 'CLOSED'
                ? 'Игроки больше не могут присоединиться, а приглашение не действует.'
                : 'Создайте новое лобби из игры, чтобы пригласить игроков снова.' }}
            </p>
          </div>
          <NuxtLink to="/games" class="btn-primary w-full shrink-0 sm:w-auto">
            <AppIcon name="play" :size="15" />
            К моим играм
          </NuxtLink>
        </section>

        <!-- Игра идёт: управление сессией и панель этапа -->
        <template v-else-if="session.status === 'RUNNING'">
          <section class="retro-panel mt-5" aria-labelledby="running-controls-title">
            <div class="flex flex-wrap items-center justify-between gap-4">
              <div class="min-w-0">
                <p class="eyebrow">Текущая игра</p>
                <h2 id="running-controls-title" class="heading-display mt-1 break-words text-2xl">
                  {{ game?.stageTitle || 'Игра идёт' }}
                </h2>
                <p class="mt-1.5 flex flex-wrap items-center gap-x-4 gap-y-1 text-sm text-muted">
                  <span class="inline-flex items-center gap-1.5">
                    <AppIcon name="users" :size="15" />
                    Игроков: <strong class="text-content">{{ session.players.length }}/30</strong>
                  </span>
                  <span class="inline-flex items-center gap-1.5">
                    <AppIcon name="clock" :size="15" />
                    Обновление: каждую секунду
                  </span>
                </p>
              </div>
              <button
                v-if="!confirmClose"
                type="button"
                class="btn-danger"
                @click="confirmClose = true"
              >
                <AppIcon name="xmark" :size="15" />
                {{ closeActionLabel }}
              </button>
            </div>
            <ConfirmInline
              v-if="confirmClose"
              class="mt-4"
              title="Завершить сессию досрочно?"
              text="Все игроки потеряют доступ, а приглашение перестанет действовать. Отменить закрытие нельзя."
              confirm-label="Да, завершить сессию"
              :busy="closing"
              @confirm="closeLobby"
              @cancel="confirmClose = false"
            />
          </section>
        </template>

        <AutoAdvanceSettings
          v-if="session.status === 'LOBBY' || session.status === 'RUNNING'"
          class="mt-6"
          :session-id="session.id"
        />

        <GamePanel
          v-if="game && (session.status === 'RUNNING' || session.status === 'FINISHED')"
          :session-id="session.id"
          :game="game"
          :disconnected="!!error"
          host
          @updated="updateGame"
        />
      </template>
    </main>
  </div>
</template>
