<script setup lang="ts">
import AppIcon from '~/components/base/AppIcon.vue'
import AppHeader from '~/components/workspace/AppHeader.vue'
import { useApi } from '~/composables/api/useApi'
import { useGameDrafts } from '~/composables/content/useGameDrafts'
import { apiEndpoints } from '~/utils/apiEndpoints'
import type { Deck } from '~/types/content/deck'
import auth from '~/middleware/auth/auth'

definePageMeta({ middleware: auth })
useHead({ title: '67 Cards — Редактор игры' })

const route = useRoute()
const { drafts, error, save } = useGameDrafts()
const game = computed(() => drafts.value.find(item => item.id === route.params.id))
const ready = ref(false)
const renaming = ref(false)
const title = ref('')
const adding = ref(false)
const api = useApi()
const collections = ref<Deck[]>([])
const loadingCollections = ref(false)
const loadedCollections = ref(false)
const collectionsError = ref('')
const editingStage = ref<string>()
const dragging = ref<string>()
const dropTarget = ref<string>()
const stages = computed(() => game.value?.stages.filter(stage => stage.type === 'QUIZ' && stage.deckId) ?? [])
const availableCollections = computed(() => {
  const selectedIds = new Set(stages.value.map(stage => stage.deckId))
  return collections.value.filter(deck => !selectedIds.has(deck.id))
})
const collectionsById = computed(() => new Map(collections.value.map(deck => [deck.id, deck])))

onMounted(() => {
  ready.value = true
  void loadCollections()
})

async function loadCollections() {
  if (loadingCollections.value) return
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
    collections.value = [...new Map(all.map(deck => [deck.id, deck])).values()]
    loadedCollections.value = true
  } catch {
    collectionsError.value = 'Не удалось загрузить коллекции.'
  } finally {
    loadingCollections.value = false
  }
}

function toggleCollections() {
  adding.value = !adding.value
  if (adding.value) void loadCollections()
}

function renameGame() {
  if (!game.value || !title.value.trim()) return
  if (save({ ...game.value, title: title.value.trim() })) renaming.value = false
}

function addCollection(deckId: string) {
  const deck = availableCollections.value.find(item => item.id === deckId)
  if (!game.value || !deck || loadingCollections.value || collectionsError.value) return
  const stage = { id: crypto.randomUUID(), type: 'QUIZ', title: deck.title, deckId }
  if (save({ ...game.value, stages: [...game.value.stages, stage] })) adding.value = false
}

function removeStage(id: string) {
  if (!game.value) return
  if (save({ ...game.value, stages: game.value.stages.filter(stage => stage.id !== id) })) {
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
    save({ ...game.value, stages: next })
  }
}

function startDrag(id: string, event: DragEvent) {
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
        <button v-if="game" type="button" class="editor-control" aria-label="Переименовать игру" @click="title = game.title; renaming = !renaming">
          <AppIcon name="pen" :size="16" />
        </button>
      </div>

      <p v-if="error" class="mx-auto mt-4 max-w-3xl text-danger" role="alert">{{ error }}</p>
      <p v-else-if="ready && !game" class="mt-8 text-center text-muted">Черновик игры не найден в этом браузере.</p>
      <section v-if="game" class="mx-auto mt-6 max-w-3xl" aria-labelledby="game-title">
        <h1 id="game-title" class="break-words text-center text-3xl font-semibold">{{ game.title }}</h1>
        <p class="mb-6 mt-2 text-center text-sm text-muted">Черновик хранится в этом браузере.</p>
        <form v-if="renaming" class="mb-3 flex flex-wrap items-end gap-2 rounded-control bg-surface p-3" @submit.prevent="renameGame">
          <label class="min-w-0 flex-1 text-sm">Название игры
            <input v-model="title" maxlength="200" class="mt-1 block min-h-11 w-full rounded-control border border-divider bg-canvas px-3 focus-visible:outline focus-visible:outline-2 focus-visible:outline-focus">
          </label>
          <button type="submit" class="editor-control" :disabled="!title.trim()">Сохранить</button>
        </form>

        <ol class="space-y-2">
          <li class="stage-row"><AppIcon name="user" :size="18" class="text-link" /> Лобби</li>
          <li v-for="(stage, index) in stages" :key="stage.id" class="rounded-control bg-surface"
            :class="{ 'outline outline-2 outline-link': dropTarget === stage.id, 'opacity-50': dragging === stage.id }"
            @dragover="dragOver(stage.id, $event)" @drop="drop(stage.id, $event)">
            <div class="stage-row">
              <span class="grid h-11 w-11 shrink-0 cursor-grab place-items-center text-muted active:cursor-grabbing" draggable="true"
                title="Перетащить коллекцию" @dragstart="startDrag(stage.id, $event)" @dragend="endDrag">
                <AppIcon name="grip" :size="16" />
              </span>
              <AppIcon name="help" :size="18" class="shrink-0 text-link" />
              <span class="min-w-0 flex-1 break-words">{{ collectionsById.get(stage.deckId ?? '')?.title ?? stage.title }}</span>
              <button type="button" class="editor-control disabled:opacity-40" :disabled="index === 0" :aria-label="`Переместить выше: ${stage.title}`" @click="moveStage(stage.id, stages[index - 1]?.id)"><AppIcon name="chevron-up" :size="14" /></button>
              <button type="button" class="editor-control disabled:opacity-40" :disabled="index === stages.length - 1" :aria-label="`Переместить ниже: ${stage.title}`" @click="moveStage(stage.id, stages[index + 1]?.id)"><AppIcon name="chevron-down" :size="14" /></button>
              <button type="button" class="editor-control" :aria-label="`Открыть коллекцию «${stage.title}»`" :aria-expanded="editingStage === stage.id" @click="editingStage = editingStage === stage.id ? undefined : stage.id"><AppIcon name="settings" :size="16" /></button>
            </div>
            <div v-if="editingStage === stage.id" class="flex flex-wrap items-center justify-between gap-2 border-t border-divider p-3">
              <NuxtLink v-if="collectionsById.has(stage.deckId ?? '')" :to="`/decks/${stage.deckId}`" class="editor-control text-link">Открыть карточки</NuxtLink>
              <p v-else-if="loadedCollections && !collectionsError" class="text-sm text-warning">Коллекция недоступна.</p>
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
