<script setup lang="ts">
import AppIcon from '~/components/base/AppIcon.vue'
import AppHeader from '~/components/workspace/AppHeader.vue'
import { gameStageTypes, useGameDrafts, type GameStageType } from '~/composables/content/useGameDrafts'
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
const preview = ref(false)
const editingStage = ref<string>()
const stageTitle = ref('')
onMounted(() => { ready.value = true })

function renameGame() {
  if (!game.value || !title.value.trim()) return
  if (save({ ...game.value, title: title.value.trim() })) renaming.value = false
}

function addStage(type: GameStageType) {
  if (!game.value) return
  const stage = { id: crypto.randomUUID(), type, title: type }
  if (save({ ...game.value, stages: [...game.value.stages, stage] })) adding.value = false
}

function renameStage(id: string) {
  if (!game.value || !stageTitle.value.trim()) return
  const stages = game.value.stages.map(stage => stage.id === id ? { ...stage, title: stageTitle.value.trim() } : stage)
  if (save({ ...game.value, stages })) editingStage.value = undefined
}

function moveStage(index: number, offset: number) {
  if (!game.value) return
  const stages = [...game.value.stages]
  const target = index + offset
  if (target < 0 || target >= stages.length) return
  const [stage] = stages.splice(index, 1)
  if (stage) {
    stages.splice(target, 0, stage)
    save({ ...game.value, stages })
  }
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
        <div v-if="game" class="flex flex-wrap items-center gap-2">
          <button v-if="!preview" type="button" class="editor-control" aria-label="Переименовать игру" @click="title = game.title; renaming = !renaming">
            <AppIcon name="pen" :size="16" />
          </button>
          <button type="button" class="editor-control" :aria-pressed="preview" @click="preview = !preview">
            <AppIcon name="eye" :size="16" /> {{ preview ? 'К редактированию' : 'Предпросмотр' }}
          </button>
          <button type="button" disabled class="editor-control bg-brand-primary opacity-60">Опубликовать</button>
        </div>
      </div>

      <p v-if="error" class="mx-auto mt-4 max-w-3xl text-danger" role="alert">{{ error }}</p>
      <p v-else-if="ready && !game" class="mt-8 text-center text-muted">Черновик игры не найден в этом браузере.</p>
      <section v-if="game" class="mx-auto mt-6 max-w-3xl" aria-labelledby="game-title">
        <h1 id="game-title" class="break-words text-center text-3xl font-semibold">{{ game.title }}</h1>
        <p class="mb-6 mt-2 text-center text-sm text-muted">Черновик хранится в этом браузере. Публикация пока недоступна.</p>
        <form v-if="renaming && !preview" class="mb-3 flex flex-wrap items-end gap-2 rounded-control bg-surface p-3" @submit.prevent="renameGame">
          <label class="min-w-0 flex-1 text-sm">Название игры
            <input v-model="title" maxlength="200" class="mt-1 block min-h-11 w-full rounded-control border border-divider bg-canvas px-3 focus-visible:outline focus-visible:outline-2 focus-visible:outline-focus">
          </label>
          <button type="submit" class="editor-control" :disabled="!title.trim()">Сохранить</button>
        </form>

        <ol class="space-y-2">
          <li class="stage-row"><AppIcon name="user" :size="18" class="text-link" /> Лобби</li>
          <li v-for="(stage, index) in game.stages" :key="stage.id" class="rounded-control bg-surface">
            <div class="stage-row">
              <AppIcon name="table" :size="18" class="text-link" />
              <span class="min-w-0 flex-1 break-words">{{ stage.title }}</span>
              <template v-if="!preview">
                <button type="button" class="editor-control disabled:opacity-40" :disabled="index === 0" :aria-label="`Переместить выше: ${stage.title}`" @click="moveStage(index, -1)"><AppIcon name="chevron-up" :size="14" /></button>
                <button type="button" class="editor-control disabled:opacity-40" :disabled="index === game.stages.length - 1" :aria-label="`Переместить ниже: ${stage.title}`" @click="moveStage(index, 1)"><AppIcon name="chevron-down" :size="14" /></button>
                <button type="button" class="editor-control" :aria-label="`Настройки этапа «${stage.title}»`" :aria-expanded="editingStage === stage.id" @click="stageTitle = stage.title; editingStage = editingStage === stage.id ? undefined : stage.id"><AppIcon name="settings" :size="16" /></button>
              </template>
            </div>
            <form v-if="!preview && editingStage === stage.id" class="flex flex-wrap items-end gap-2 border-t border-divider p-3" @submit.prevent="renameStage(stage.id)">
              <label class="min-w-0 flex-1 text-sm">Название этапа
                <input v-model="stageTitle" maxlength="200" class="mt-1 block min-h-11 w-full rounded-control border border-divider bg-canvas px-3 focus-visible:outline focus-visible:outline-2 focus-visible:outline-focus">
              </label>
              <button type="submit" class="editor-control" :disabled="!stageTitle.trim()">Сохранить</button>
            </form>
          </li>
          <li v-if="!preview">
            <button type="button" class="editor-control w-full justify-start" :aria-expanded="adding" @click="adding = !adding"><AppIcon name="plus" :size="16" /> Добавить этап</button>
            <div v-if="adding" class="mt-2 flex flex-wrap gap-2 rounded-control bg-surface p-3">
              <button v-for="type in gameStageTypes" :key="type" type="button" class="editor-control" @click="addStage(type)">{{ type }}</button>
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
