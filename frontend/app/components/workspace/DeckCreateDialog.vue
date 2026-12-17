<script setup lang="ts">
import AppIcon from '~/components/base/AppIcon.vue'
import { useApi } from '~/composables/api/useApi'
import { apiEndpoints } from '~/utils/apiEndpoints'
import { collectionTemplates, defaultCategoryTitle } from '~/utils/content/templates'
import type { Deck } from '~/types/content/deck'

const emit = defineEmits<{ close: []; created: [deck: Deck] }>()
const api = useApi()

const titleInput = ref<HTMLInputElement | null>(null)
const newTitle = ref('')
const newMode = ref<'normal' | 'game'>('normal')
const newGameMode = ref<'QUIZ' | 'JEOPARDY'>('QUIZ')
const newDescription = ref('')
const newTemplate = ref('')
const saving = ref(false)
const error = ref('')

const templates = computed(() => collectionTemplates.filter(item => item.mode === newMode.value))
watch(newMode, () => { newTemplate.value = '' })

function selectTemplateTitle(title: string) {
  if (!newTitle.value.trim() || collectionTemplates.some(template => template.title === newTitle.value)) newTitle.value = title
}

async function submit() {
  const title = newTitle.value.trim()
  if (!title) {
    error.value = 'Укажите название коллекции.'
    return
  }
  saving.value = true
  error.value = ''
  try {
    const deck = await api.request(apiEndpoints.decks.create, {
      body: { title, description: newDescription.value.trim(), isPublic: false, type: newMode.value === 'game' ? newGameMode.value : 'NORMAL' },
    })
    const template = collectionTemplates.find(item => item.id === newTemplate.value && item.mode === newMode.value)
    if (template) {
      try {
        // Карточки без названия категории создаются как есть; категории шаблона
        // получают серверные идентификаторы и переносятся в карточки.
        const cards = template.cards.map(({ categoryId: _categoryKey, ...card }) => card)
        if (deck.type === 'JEOPARDY') {
          const categoryIds = new Map<string, string>()
          const categories = template.categories?.length ? template.categories : [{ key: '', title: defaultCategoryTitle }]
          for (const category of categories) {
            const created = await api.request(apiEndpoints.categories(deck.id).create, { body: { title: category.title } })
            categoryIds.set(category.key, created.id)
          }
          const fallbackId = categoryIds.values().next().value
          const mapped = template.cards.map(({ categoryId, ...card }) => ({
            ...card,
            categoryId: categoryIds.get(categoryId ?? '') ?? fallbackId ?? null,
          }))
          await api.request(apiEndpoints.cards(deck.id).createBatch, { body: { cards: mapped } })
        } else {
          await api.request(apiEndpoints.cards(deck.id).createBatch, { body: { cards } })
        }
      } catch {
        emit('created', deck)
        return
      }
    } else if (deck.type === 'JEOPARDY') {
      try { await api.request(apiEndpoints.categories(deck.id).create, { body: { title: defaultCategoryTitle } }) }
      catch { /* коллекция остаётся созданной; категорию можно добавить в редакторе. */ }
    }
    emit('created', deck)
  } catch {
    error.value = 'Не удалось создать коллекцию. Проверьте соединение и повторите.'
  } finally {
    saving.value = false
  }
}

onMounted(async () => {
  document.addEventListener('keydown', onKey)
  await nextTick()
  titleInput.value?.focus()
})
onBeforeUnmount(() => document.removeEventListener('keydown', onKey))
function onKey(event: KeyboardEvent) {
  if (event.key === 'Escape' && !saving.value) emit('close')
}
</script>

<template>
  <Teleport to="body">
    <div class="fixed inset-0 z-50 flex items-start justify-center overflow-y-auto bg-navy-950/55 p-4 py-8 backdrop-blur-sm" @click.self="!saving && emit('close')">
      <form role="dialog" aria-modal="true" aria-labelledby="create-deck-heading" class="retro-panel w-full max-w-2xl !shadow-retro-lg animate-pop-in" @submit.prevent="submit">
        <div class="flex items-start justify-between gap-3">
          <div>
            <p class="eyebrow">Новая коллекция</p>
            <h2 id="create-deck-heading" class="heading-display mt-1 text-2xl">Создать коллекцию</h2>
          </div>
          <button type="button" class="icon-btn" aria-label="Закрыть" :disabled="saving" @click="emit('close')">
            <AppIcon name="xmark" :size="16" />
          </button>
        </div>

        <label for="new-deck-title" class="mb-1.5 mt-5 block text-sm font-semibold">Название</label>
        <input id="new-deck-title" ref="titleInput" v-model="newTitle" type="text" maxlength="200" class="retro-field" placeholder="Например, История Санкт-Петербурга" :disabled="saving">

        <label for="new-deck-description" class="mb-1.5 mt-4 block text-sm font-semibold">Описание <span class="font-normal text-muted">— необязательно</span></label>
        <textarea id="new-deck-description" v-model="newDescription" rows="2" maxlength="2000" class="retro-field resize-y" placeholder="Для чего эта коллекция" :disabled="saving" />

        <fieldset class="mt-5">
          <legend class="mb-1.5 text-sm font-semibold">Тип коллекции</legend>
          <div class="grid grid-cols-2 gap-2">
            <button type="button" class="min-h-12 rounded-control border-2 px-4 py-2 text-left text-sm font-semibold transition-all duration-150" :class="newMode === 'normal' ? 'border-navy-600 bg-navy-600 text-peach-100 shadow-retro-sm' : 'border-divider bg-surface hover:-translate-y-0.5 hover:bg-peach-100 hover:shadow-retro-sm'" :aria-pressed="newMode === 'normal'" :disabled="saving" @click="newMode = 'normal'">Обычная коллекция<span class="mt-0.5 block text-xs font-normal opacity-80">Карточки для повторения</span></button>
            <button type="button" class="min-h-12 rounded-control border-2 px-4 py-2 text-left text-sm font-semibold transition-all duration-150" :class="newMode === 'game' ? 'border-navy-600 bg-navy-600 text-peach-100 shadow-retro-sm' : 'border-divider bg-surface hover:-translate-y-0.5 hover:bg-peach-100 hover:shadow-retro-sm'" :aria-pressed="newMode === 'game'" :disabled="saving" @click="newMode = 'game'">Игровая коллекция<span class="mt-0.5 block text-xs font-normal opacity-80">Для викторины или «Своей игры»</span></button>
          </div>
        </fieldset>

        <fieldset v-if="newMode === 'game'" class="mt-4">
          <legend class="mb-1.5 text-sm font-semibold">Игровой режим</legend>
          <div class="flex flex-wrap gap-2">
            <button type="button" class="min-h-11 rounded-control border-2 px-4 text-sm font-semibold transition-all" :class="newGameMode === 'QUIZ' ? 'border-teal-600 bg-teal-50 text-teal-800' : 'border-divider bg-surface hover:bg-peach-100'" :aria-pressed="newGameMode === 'QUIZ'" :disabled="saving" @click="newGameMode = 'QUIZ'">Викторина</button>
            <button type="button" class="min-h-11 rounded-control border-2 px-4 text-sm font-semibold transition-all" :class="newGameMode === 'JEOPARDY' ? 'border-terracotta-500 bg-terracotta-50 text-terracotta-700' : 'border-divider bg-surface hover:bg-peach-100'" :aria-pressed="newGameMode === 'JEOPARDY'" :disabled="saving" @click="newGameMode = 'JEOPARDY'">Своя игра</button>
          </div>
        </fieldset>

        <fieldset class="mt-5">
          <legend class="mb-1.5 text-sm font-semibold">Стартовые карточки</legend>
          <div class="grid gap-2 sm:grid-cols-2">
            <label v-for="template in templates" :key="template.id" class="relative flex min-h-11 cursor-pointer items-start gap-2.5 rounded-control border-2 p-3 transition-colors has-[:focus-visible]:ring-2 has-[:focus-visible]:ring-teal-600 has-[:focus-visible]:ring-offset-2" :class="newTemplate === template.id ? 'border-teal-500 bg-teal-50' : 'border-divider bg-surface hover:border-navy-300 hover:bg-peach-50'">
              <input v-model="newTemplate" type="radio" :value="template.id" :disabled="saving" class="sr-only" @change="selectTemplateTitle(template.title)">
              <span class="min-w-0 flex-1 text-sm">
                <span class="flex items-start gap-2 font-semibold">
                  <span class="min-w-0 flex-1">{{ template.title }}</span>
                  <AppIcon v-if="newTemplate === template.id" name="check" :size="16" class="mt-0.5 shrink-0 text-teal-700" aria-hidden="true" />
                </span>
                <span class="mt-0.5 line-clamp-1 block text-xs text-muted">Вопрос: {{ template.cards[0]?.front?.blocks[0]?.content }}</span>
                <span class="line-clamp-1 block text-xs text-muted">Ответ: {{ template.cards[0]?.back?.blocks[0]?.content }}</span>
              </span>
            </label>
            <label class="relative flex min-h-11 cursor-pointer items-center gap-2.5 rounded-control border-2 p-3 text-sm font-medium transition-colors has-[:focus-visible]:ring-2 has-[:focus-visible]:ring-teal-600 has-[:focus-visible]:ring-offset-2 sm:col-span-2" :class="newTemplate === '' ? 'border-teal-500 bg-teal-50' : 'border-divider bg-surface hover:border-navy-300 hover:bg-peach-50'">
              <input v-model="newTemplate" type="radio" value="" :disabled="saving" class="sr-only">
              <span class="min-w-0 flex-1">Пустая коллекция — добавлю карточки сам</span>
              <AppIcon v-if="newTemplate === ''" name="check" :size="16" class="shrink-0 text-teal-700" aria-hidden="true" />
            </label>
          </div>
        </fieldset>

        <p v-if="error" class="mt-4 text-sm font-semibold text-danger" role="alert"><span aria-hidden="true">✕ </span>{{ error }}</p>

        <div class="mt-6 flex flex-wrap items-center gap-2 border-t-2 border-dashed border-divider pt-4">
          <button type="submit" class="btn-primary" :disabled="saving || !newTitle.trim()">
            <AppIcon name="plus" :size="16" /> {{ saving ? 'Создаём…' : 'Создать коллекцию' }}
          </button>
          <button type="button" class="btn-ghost" :disabled="saving" @click="emit('close')">Отмена</button>
        </div>
      </form>
    </div>
  </Teleport>
</template>
