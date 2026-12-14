<script setup lang="ts">
import AppIcon from '~/components/base/AppIcon.vue'
import AppHeader from '~/components/workspace/AppHeader.vue'
import { useApi } from '~/composables/api/useApi'
import { gameError, useGameDrafts } from '~/composables/content/useGameDrafts'
import { apiEndpoints } from '~/utils/apiEndpoints'
import type { Deck } from '~/types/content/deck'
import type { GameDraft, LegacyGame } from '~/types/content/game'
import auth from '~/middleware/auth/auth'

definePageMeta({ middleware: auth })
useHead({ title: '67 Cards — Редактор игры' })

const route = useRoute()
const { legacy, legacyLoaded, error: listError, removeTransferred, storageKey } = useGameDrafts({ list: false })
let requestGeneration = 0
const serverGame = ref<GameDraft>()
const error = ref('')
const pending = ref(false)
let leavingForLobby = false
const localMode = computed(() => route.query.local === '1')
const localGame = computed(() => legacy.value.find(item => item.id === route.params.id))
const validStages = (value: unknown): value is LegacyGame['stages'] => Array.isArray(value) && value.every(stage => stage && typeof stage === 'object' && typeof stage.id === 'string' && typeof stage.type === 'string' && typeof stage.title === 'string' && (stage.deckId == null || typeof stage.deckId === 'string'))
const validLocal = computed(() => !localGame.value || (typeof localGame.value.title === 'string' && validStages(localGame.value.stages)))
const game = computed(() => localMode.value ? localGame.value : serverGame.value)
async function loadGame() {
  const generation = ++requestGeneration
  const key = storageKey.value
  const id = String(route.params.id)
  serverGame.value = undefined
  error.value = ''
  pending.value = false
  ready.value = false
  if (!key || !legacyLoaded.value) return
  if (localMode.value) { ready.value = true; return }
  pending.value = true
  try {
    const result = await api.request(apiEndpoints.events.get(id))
    if (generation === requestGeneration && key === storageKey.value) serverGame.value = result
  } catch (failure) {
    if (generation !== requestGeneration || key !== storageKey.value) return
    if ((failure as { statusCode?: number }).statusCode === 404 && legacy.value.some(item => item.id === id)) {
      await navigateTo({ path: route.path, query: { local: '1' } }, { replace: true })
    } else error.value = gameError(failure)
  } finally {
    if (generation === requestGeneration && key === storageKey.value) { pending.value = false; ready.value = true }
  }
}
function discardAndReload() {
  clearTimeout(renameTimer)
  renaming.value = false
  title.value = ''
  void loadGame()
}
async function save(draft: LegacyGame) {
  if (!serverGame.value || pending.value || localMode.value) return false
  const generation = requestGeneration
  const key = storageKey.value
  pending.value = true
  error.value = ''
  try {
    const result = await api.request(apiEndpoints.events.save(draft.id), { body: { title: draft.title, revision: serverGame.value.revision, stages: draft.stages } })
    if (generation !== requestGeneration || key !== storageKey.value) return false
    serverGame.value = result
    return true
  } catch (failure) { if (generation === requestGeneration && key === storageKey.value) error.value = gameError(failure); return false }
  finally { if (generation === requestGeneration && key === storageKey.value) pending.value = false }
}
async function transfer() {
  const source = localGame.value
  const key = storageKey.value
  if (!source || !key || pending.value) return
  if (!validLocal.value) { error.value = 'Перенос заблокирован: данные черновика имеют неверный формат. Данные сохранены в браузере.'; return }
  if (source.stages.some(stage => stage.type !== 'QUIZ' && stage.type !== 'Викторина')) { error.value = 'Перенос заблокирован: в черновике есть нестандартный этап.'; return }
  const extraFields = Object.keys(source).some(field => !['id', 'title', 'updatedAt', 'stages'].includes(field)) || source.stages.some(stage => Object.keys(stage).some(field => !['id', 'type', 'title', 'deckId'].includes(field)))
  if (extraFields) { error.value = 'Перенос заблокирован: в черновике есть дополнительные данные, которые сервер пока не поддерживает.'; return }
  const snapshot = JSON.parse(JSON.stringify(source)) as LegacyGame
  const stages = snapshot.stages.map(stage => ({ id: stage.id, type: stage.type === 'Викторина' ? 'QUIZ' : stage.type, title: stage.title, deckId: stage.deckId ?? null }))
  const generation = requestGeneration
  pending.value = true
  error.value = ''
  try {
    const result = await api.request(apiEndpoints.events.save(snapshot.id), { body: { title: snapshot.title, revision: 0, stages } })
    if (generation !== requestGeneration || key !== storageKey.value) return
    const returned = result.stages.map(stage => ({ id: stage.id, type: stage.type, title: stage.title, deckId: stage.deckId ?? null }))
    if (result.id !== snapshot.id || result.title !== snapshot.title || JSON.stringify(returned) !== JSON.stringify(stages)) throw new Error('mismatch')
    if (!removeTransferred(snapshot, key)) throw new Error('local changed')
    serverGame.value = result
    await navigateTo(`/games/${result.id}`, { replace: true })
  } catch (failure) {
    if (generation !== requestGeneration || key !== storageKey.value) return
    error.value = failure instanceof Error && ['mismatch', 'local changed'].includes(failure.message) ? 'Перенос не подтверждён: локальные или серверные данные отличаются. Локальная запись сохранена.' : `Перенос не выполнен. ${gameError(failure)}`
  } finally { if (generation === requestGeneration && key === storageKey.value) pending.value = false }
}
async function openLobby() {
  if (!serverGame.value || pending.value) return
  clearTimeout(renameTimer)
  if (renaming.value && title.value.trim() !== serverGame.value.title) {
    if (!title.value.trim()) { error.value = 'Введите название игры.'; return }
    if (!await save({ ...serverGame.value, title: title.value.trim() })) return
  }
  pending.value = true
  error.value = ''
  const generation = requestGeneration
  const key = storageKey.value
  try {
    const session = await api.request(apiEndpoints.sessions.open(serverGame.value.id))
    if (generation === requestGeneration && key === storageKey.value) { leavingForLobby = true; await navigateTo(`/sessions/${session.id}`) }
  } catch (failure) {
    if (generation === requestGeneration && key === storageKey.value) error.value = `Не удалось открыть лобби. ${gameError(failure)} Повторное открытие того же мероприятия возвращает уже созданное лобби с прежней опубликованной версией.`
  } finally { leavingForLobby = false; if (generation === requestGeneration && key === storageKey.value) pending.value = false }
}
const ready = ref(false)
const renaming = ref(false)
const title = ref('')
let renameTimer: ReturnType<typeof setTimeout> | undefined
const adding = ref(false)
const api = useApi()
const collections = ref<Deck[]>([])
const loadingCollections = ref(false)
const loadedCollections = ref(false)
const collectionsError = ref('')
const editingStage = ref<string>()
const dragging = ref<string>()
const dropTarget = ref<string>()
const stages = computed(() => validStages(game.value?.stages) ? game.value.stages : [])
const availableCollections = computed(() => {
  const selectedIds = new Set(stages.value.map(stage => stage.deckId))
  return collections.value.filter(deck => !selectedIds.has(deck.id))
})
const collectionsById = computed(() => new Map(collections.value.map(deck => [deck.id, deck])))
const deckStatuses = ref<Record<string, 'checking' | 'available' | 'unavailable' | 'unknown'>>({})
let deckCheckGeneration = 0
// Список автора не включает чужие публичные коллекции; доступ проверяем отдельно.
watch([() => game.value?.stages, storageKey], async () => {
  const generation = ++deckCheckGeneration
  const key = storageKey.value
  const ids = [...new Set(stages.value.map(stage => stage.deckId).filter((id): id is string => !!id))]
  deckStatuses.value = Object.fromEntries(ids.map(id => [id, 'checking']))
  await Promise.all(ids.map(async id => {
    try {
      const deck = await api.request(apiEndpoints.decks.get(id))
      if (generation === deckCheckGeneration && key === storageKey.value) deckStatuses.value[id] = deck.type === 'QUIZ' ? 'available' : 'unavailable'
    } catch (failure) {
      if (generation === deckCheckGeneration && key === storageKey.value) {
        const status = (failure as { statusCode?: number }).statusCode
        deckStatuses.value[id] = status === 403 || status === 404 ? 'unavailable' : 'unknown'
      }
    }
  }))
}, { immediate: true })

async function changeCollection(stageId: string, event: Event) {
  if (!game.value) return
  const select = event.target as HTMLSelectElement
  const deckId = select.value
  if (!deckId) return
  await save({ ...game.value, stages: game.value.stages.map(stage => stage.id === stageId ? { ...stage, deckId } : stage) })
  // Возвращаем значение в соответствие с сервером и при ошибке сохранения.
  select.value = game.value?.stages.find(stage => stage.id === stageId)?.deckId ?? ''
}

onMounted(() => {
  watch([() => route.params.id, storageKey], () => {
    renaming.value = false
    title.value = ''
    adding.value = false
    editingStage.value = undefined
    endDrag()
  }, { flush: 'sync' })
  watch([() => route.fullPath, storageKey, legacyLoaded], () => { void loadGame() }, { immediate: true, flush: 'sync' })
  watch(storageKey, () => { collections.value = []; loadedCollections.value = false; loadingCollections.value = false; void loadCollections() }, { immediate: true, flush: 'sync' })
})

async function loadCollections() {
  if (loadingCollections.value || !storageKey.value) return
  const key = storageKey.value
  loadingCollections.value = true
  collectionsError.value = ''
  try {
    const all: Deck[] = []
    let pageNumber = 0
    let totalPages: number
    do {
      const page = await api.request(apiEndpoints.decks.list, {
        query: { page: pageNumber, size: 100, sort: ['title,asc', 'id,asc'] },
      })
      all.push(...page.content.filter(deck => deck.type === 'QUIZ'))
      totalPages = page.totalPages
      pageNumber++
    } while (pageNumber < totalPages)
    if (key !== storageKey.value) return
    collections.value = [...new Map(all.map(deck => [deck.id, deck])).values()]
    loadedCollections.value = true
  } catch {
    if (key === storageKey.value) collectionsError.value = 'Не удалось загрузить коллекции.'
  } finally {
    if (key === storageKey.value) loadingCollections.value = false
  }
}

function toggleCollections() {
  adding.value = !adding.value
  if (adding.value) void loadCollections()
}

async function renameGame() {
  if (!game.value || !title.value.trim()) return
  clearTimeout(renameTimer)
  if (title.value.trim() === game.value.title) { renaming.value = false; return }
  if (await save({ ...game.value, title: title.value.trim() })) renaming.value = false
}
async function toggleRename() {
  if (!game.value) return
  if (renaming.value) { await renameGame(); return }
  title.value = game.value.title
  renaming.value = true
}
function scheduleRename() {
  clearTimeout(renameTimer)
  renameTimer = setTimeout(() => {
    if (serverGame.value && title.value.trim() && title.value.trim() !== serverGame.value.title && !pending.value) {
      void save({ ...serverGame.value, title: title.value.trim() })
    }
  }, 700)
}
watch(pending, (busy) => {
  if (!busy && renaming.value && serverGame.value && title.value.trim() && title.value.trim() !== serverGame.value.title && !error.value) scheduleRename()
})
function warnUnsaved(event: BeforeUnloadEvent) {
  if (pending.value || (renaming.value && serverGame.value && title.value.trim() !== serverGame.value.title)) {
    event.preventDefault()
    event.returnValue = ''
  }
}
onMounted(() => window.addEventListener('beforeunload', warnUnsaved))
onBeforeUnmount(() => window.removeEventListener('beforeunload', warnUnsaved))
onBeforeUnmount(() => clearTimeout(renameTimer))
onBeforeRouteLeave(async () => {
  if (leavingForLobby) return
  clearTimeout(renameTimer)
  if (pending.value) return false
  if (renaming.value && serverGame.value && title.value.trim() !== serverGame.value.title) {
    if (!title.value.trim()) { error.value = 'Введите название игры перед выходом.'; return false }
    return await save({ ...serverGame.value, title: title.value.trim() })
  }
})

async function addCollection(deckId: string) {
  const deck = availableCollections.value.find(item => item.id === deckId)
  if (!game.value || !deck || loadingCollections.value || collectionsError.value) return
  const stage = { id: crypto.randomUUID(), type: 'QUIZ', title: deck.title, deckId }
  if (await save({ ...game.value, stages: [...game.value.stages, stage] })) adding.value = false
}

async function removeStage(id: string) {
  if (!game.value) return
  if (await save({ ...game.value, stages: game.value.stages.filter(stage => stage.id !== id) })) {
    editingStage.value = undefined
  }
}

function moveStage(id: string, targetId?: string) {
  if (!game.value || !targetId || id === targetId) return
  const next = [...game.value.stages]
  const from = next.findIndex(stage => stage.id === id)
  const to = next.findIndex(stage => stage.id === targetId)
  if (from < 0 || to < 0) return
  const [moved] = next.splice(from, 1)
  if (moved) {
    next.splice(to, 0, moved)
    void save({ ...game.value, stages: next })
  }
}

function startDrag(id: string, event: DragEvent) {
  if (pending.value || localMode.value) return
  dragging.value = id
  if (event.dataTransfer) {
    event.dataTransfer.setData('text/plain', id)
    event.dataTransfer.effectAllowed = 'move'
    const row = (event.currentTarget as HTMLElement).closest('li')
    if (row) event.dataTransfer.setDragImage(row, 20, 20)
  }
}

function dragOver(id: string, event: DragEvent) {
  if (!dragging.value) return
  event.preventDefault()
  dropTarget.value = dragging.value === id ? undefined : id
}

function endDrag() {
  dragging.value = undefined
  dropTarget.value = undefined
}

function drop(id: string, event: DragEvent) {
  if (!dragging.value) return
  event.preventDefault()
  moveStage(dragging.value, id)
  endDrag()
}
</script>

<template>
  <div>
    <AppHeader hide-collections />
    <main class="mx-auto max-w-[1312px] px-4 pb-12 pt-6 sm:px-8 lg:px-16">
      <div class="flex flex-wrap items-center justify-between gap-2 border-b border-divider pb-4">
        <NuxtLink to="/" aria-label="Вернуться в рабочее пространство" class="editor-control">
          <AppIcon name="arrow-left" :size="18" />
        </NuxtLink>
        <button v-if="game && !localMode" :disabled="pending" type="button" class="editor-control" aria-label="Переименовать игру" @click="toggleRename">
          <AppIcon name="pen" :size="16" />
        </button>
      </div>

      <p v-if="error || listError" class="mx-auto mt-4 max-w-3xl text-danger" role="alert">{{ error || listError }}</p>
      <p v-if="pending" class="mx-auto mt-4 max-w-3xl text-muted" role="status">Выполняем запрос…</p>
      <button v-if="error && !localMode" type="button" class="editor-control" :disabled="pending" @click="discardAndReload">Отбросить несохранённые изменения и обновить</button>
      <p v-if="ready && !game && !pending && !error" class="mt-8 text-center text-muted">Черновик игры не найден.</p>
      <section v-if="game" class="mx-auto mt-6 max-w-3xl" aria-labelledby="game-title">
        <h1 id="game-title" class="break-words text-center text-3xl font-semibold">{{ game.title }}</h1>
        <p class="mb-6 mt-2 text-center text-sm text-muted" role="status">{{ localMode ? 'Локальный черновик доступен только в этом браузере.' : pending ? 'Сохраняем изменения…' : renaming && serverGame && title.trim() !== serverGame.title ? 'Есть несохранённые изменения названия.' : 'Изменения сохранены.' }}</p>
        <div v-if="localMode" class="mb-4"><button type="button" class="editor-control" :disabled="pending || loadingCollections" @click="transfer">Перенести на сервер</button><p class="text-sm text-muted">Локальная запись удалится только после подтверждения переноса. Недоступные коллекции сохранятся как ссылки: их можно заменить после переноса.</p></div>
        <div v-else class="mb-6 flex flex-wrap items-center justify-center gap-3"><button type="button" class="inline-flex min-h-11 items-center gap-2 rounded-control bg-brand-primary px-5 font-semibold hover:bg-brand-primary-hover focus-visible:outline focus-visible:outline-2 focus-visible:outline-focus disabled:opacity-50" :disabled="pending" @click="openLobby"><AppIcon name="play" :size="16" /> Играть</button></div>
        <details v-if="localMode" class="mb-4"><summary>Показать исходные данные черновика</summary><pre class="whitespace-pre-wrap break-all">{{ JSON.stringify(localGame, null, 2) }}</pre></details>
        <fieldset :disabled="pending || localMode">
        <form v-if="renaming" class="mb-3 flex flex-wrap items-end gap-2 rounded-control bg-surface p-3" @submit.prevent="renameGame">
          <label class="min-w-0 flex-1 text-sm">Название игры
            <input v-model="title" maxlength="200" class="mt-1 block min-h-11 w-full rounded-control border border-divider bg-canvas px-3 focus-visible:outline focus-visible:outline-2 focus-visible:outline-focus" @input="scheduleRename">
          </label>
          <button type="submit" class="editor-control" :disabled="!title.trim()">Готово</button>
        </form>

        <ol class="space-y-2">
          <li class="stage-row"><AppIcon name="user" :size="18" class="text-link" /> Лобби</li>
          <li
            v-for="(stage, index) in stages" :key="stage.id" class="rounded-control bg-surface"
            :class="{ 'outline outline-2 outline-link': dropTarget === stage.id, 'opacity-50': dragging === stage.id }"
            @dragover="dragOver(stage.id, $event)" @drop="drop(stage.id, $event)">
            <div class="stage-row">
              <span
                class="grid h-11 w-11 shrink-0 cursor-grab place-items-center text-muted active:cursor-grabbing" draggable="true"
                title="Перетащить коллекцию" @dragstart="startDrag(stage.id, $event)" @dragend="endDrag">
                <AppIcon name="grip" :size="16" />
              </span>
              <AppIcon name="help" :size="18" class="shrink-0 text-link" />
              <span class="min-w-0 flex-1 break-words">{{ collectionsById.get(stage.deckId ?? '')?.title ?? stage.title }} <span v-if="stage.type !== 'QUIZ'">(неподдерживаемый тип: {{ stage.type }})</span><span v-else-if="!stage.deckId"> (коллекция не выбрана)</span><span v-else-if="deckStatuses[stage.deckId] === 'unavailable'"> (коллекция недоступна)</span><span v-else-if="deckStatuses[stage.deckId] === 'unknown'"> (не удалось проверить доступ к коллекции)</span><span v-else-if="deckStatuses[stage.deckId] === 'checking'"> (проверяем доступ)</span></span>
              <button type="button" class="editor-control disabled:opacity-40" :disabled="index === 0" :aria-label="`Переместить выше: ${stage.title}`" @click="moveStage(stage.id, stages[index - 1]?.id)"><AppIcon name="chevron-up" :size="14" /></button>
              <button type="button" class="editor-control disabled:opacity-40" :disabled="index === stages.length - 1" :aria-label="`Переместить ниже: ${stage.title}`" @click="moveStage(stage.id, stages[index + 1]?.id)"><AppIcon name="chevron-down" :size="14" /></button>
              <button type="button" class="editor-control" :aria-label="`Открыть коллекцию «${stage.title}»`" :aria-expanded="editingStage === stage.id" @click="editingStage = editingStage === stage.id ? undefined : stage.id"><AppIcon name="settings" :size="16" /></button>
            </div>
            <div v-if="editingStage === stage.id" class="flex flex-wrap items-center justify-between gap-2 border-t border-divider p-3">
              <NuxtLink v-if="collectionsById.has(stage.deckId ?? '')" :to="`/decks/${stage.deckId}`" class="editor-control text-link">Открыть карточки</NuxtLink>
              <p v-else-if="stage.deckId" class="text-sm text-warning">{{ deckStatuses[stage.deckId] === 'unavailable' ? 'Коллекция недоступна. Выберите другую или уберите этап.' : deckStatuses[stage.deckId] === 'unknown' ? 'Не удалось проверить доступ к коллекции.' : 'Коллекции нет в списке ваших коллекций.' }}</p>
              <label v-if="!localMode" class="text-sm">Прикрепить или заменить коллекцию
                <select class="editor-control ml-2" :value="stage.deckId ?? ''" :disabled="loadingCollections || !!collectionsError" @change="changeCollection(stage.id, $event)">
                  <option value="" disabled>Выберите коллекцию</option>
                  <option v-if="stage.deckId && !collectionsById.has(stage.deckId)" :value="stage.deckId">Текущая коллекция</option>
                  <option v-for="deck in collections" :key="deck.id" :value="deck.id">{{ deck.title }}</option>
                </select>
              </label>
              <button type="button" class="editor-control text-danger" @click="removeStage(stage.id)">Убрать из игры</button>
            </div>
          </li>
          <li>
            <button type="button" class="editor-control w-full justify-start" :aria-expanded="adding" @click="toggleCollections"><AppIcon name="plus" :size="16" /> Добавить коллекцию</button>
            <div v-if="adding" class="mt-2 rounded-control bg-surface p-3">
              <p v-if="loadingCollections" class="text-sm text-muted" role="status">Загружаем коллекции…</p>
              <div v-else-if="collectionsError" class="flex flex-wrap items-center gap-2">
                <p class="text-sm text-danger" role="alert">{{ collectionsError }}</p>
                <button type="button" class="editor-control" @click="loadCollections">Повторить</button>
              </div>
              <p v-else-if="!availableCollections.length" class="text-sm text-muted">{{ collections.length ? 'Все коллекции для викторины уже добавлены.' : 'У вас пока нет коллекций типа «Игра».' }}</p>
              <ul v-else class="space-y-2" aria-label="Коллекции для викторины">
                <li v-for="deck in availableCollections" :key="deck.id">
                  <button type="button" class="editor-control w-full justify-start text-left" @click="addCollection(deck.id)">
                    <AppIcon name="plus" :size="14" class="shrink-0" />
                    <span class="min-w-0 break-words">{{ deck.title }}</span>
                  </button>
                </li>
              </ul>
            </div>
          </li>
          <li class="stage-row"><AppIcon name="list" :size="18" class="text-link" /> Результаты</li>
        </ol>
        </fieldset>
      </section>
    </main>
  </div>
</template>

<style scoped>
.editor-control {
  @apply inline-flex min-h-11 min-w-11 items-center justify-center gap-2 rounded-control bg-raised px-3 text-sm text-content focus-visible:outline focus-visible:outline-2 focus-visible:outline-focus;
}
.editor-control:not(:disabled):hover {
  @apply text-link;
}
.stage-row {
  @apply flex min-h-14 items-center gap-2 rounded-control bg-surface px-3 py-1.5;
}
</style>
