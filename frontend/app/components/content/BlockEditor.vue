<script setup lang="ts">
import AppIcon from '~/components/base/AppIcon.vue'
import BlockInsertMenu from '~/components/content/BlockInsertMenu.vue'
import CardTableEditor from '~/components/content/CardTableEditor.vue'
import type { ContentBlock, ContentBlockType } from '~/types/content/card'

// Редактор одного блока. Работает по v-model (не мутирует prop напрямую):
// на любое изменение эмитит новый объект блока через update:modelValue.
// `side` задаёт типографику: front (вопрос) — крупнее/жирнее, back (ответ) — обычный.
const props = defineProps<{
  modelValue: ContentBlock
  side: 'front' | 'back'
  disabled?: boolean
  showInsert?: boolean
}>()
const emit = defineEmits<{
  'update:modelValue': [block: ContentBlock]
  remove: []
  insert: [type: ContentBlockType]
}>()

function patch(partial: Partial<ContentBlock>): ContentBlock {
  return { ...props.modelValue, ...partial }
}

// --- text ---
const text = computed({
  get: () => props.modelValue.content ?? '',
  set: (value: string) => emit('update:modelValue', patch({ content: value })),
})

// Типографика стороны: вопрос — заметно крупнее и жирнее, ответ — обычный.
const isFront = computed(() => props.side === 'front')

// --- list ---
const listItems = computed(() => {
  const data = props.modelValue.data as { items?: unknown } | undefined
  return Array.isArray(data?.items) ? (data.items as string[]) : []
})
function setItem(index: number, value: string) {
  const items = [...listItems.value]
  items[index] = value
  emit('update:modelValue', patch({ data: { ...(typeof props.modelValue.data === 'object' && props.modelValue.data ? props.modelValue.data : {}), items } }))
}
function addItem() {
  emit('update:modelValue', patch({ data: { ...(typeof props.modelValue.data === 'object' && props.modelValue.data ? props.modelValue.data : {}), items: [...listItems.value, ''] } }))
}
function removeItem(index: number) {
  const items = listItems.value.filter((_, i) => i !== index)
  emit('update:modelValue', patch({ data: { ...(typeof props.modelValue.data === 'object' && props.modelValue.data ? props.modelValue.data : {}), items } }))
}

// --- table ---
const tableRows = computed({
  get: () => {
    const data = props.modelValue.data as { rows?: unknown } | undefined
    return Array.isArray(data?.rows) && data.rows.every(row => Array.isArray(row)) ? (data.rows as string[][]) : [['', ''], ['', '']]
  },
  set: (rows: string[][]) => emit('update:modelValue', patch({ data: { ...(typeof props.modelValue.data === 'object' && props.modelValue.data ? props.modelValue.data : {}), rows } })),
})
</script>

<template>
  <!-- Блок без собственной «коробки»: текст редактируется инлайн. «+» слева — вставка блока. -->
  <div class="group relative flex items-start gap-1 rounded-control px-1 transition-colors hover:bg-surface/40">
    <!-- Кнопка вставки слева (появляется при наведении на блок). -->
    <div v-if="showInsert" class="mt-0.5 shrink-0 opacity-0 transition-opacity group-hover:opacity-100 focus-within:opacity-100">
      <BlockInsertMenu @select="emit('insert', $event)" />
    </div>

    <div class="min-w-0 flex-1">
      <!-- text -->
      <textarea
        v-if="modelValue.type === 'text'"
        v-model="text"
        rows="1"
        :disabled="disabled"
        placeholder="Текст (поддерживает **жирный**, *курсив*)"
        class="w-full resize-y bg-transparent px-1 py-1 leading-6 text-content placeholder:text-muted focus-visible:outline-none"
        :class="isFront ? 'text-lg font-semibold' : 'text-[15px]'"
      />

      <!-- list -->
      <div v-else-if="modelValue.type === 'list'" class="space-y-0.5">
        <div v-for="(item, index) in listItems" :key="index" class="flex items-start gap-1">
          <span class="mt-1.5 text-muted">•</span>
          <input
            :value="item"
            :disabled="disabled"
            class="min-h-8 flex-1 bg-transparent px-1 py-1 text-content placeholder:text-muted focus-visible:outline-none"
            :class="isFront ? 'text-lg font-semibold' : 'text-[15px]'"
            placeholder="Пункт списка"
            @input="setItem(index, ($event.target as HTMLInputElement).value)"
          >
          <button type="button" :disabled="disabled" class="grid h-8 w-8 place-items-center rounded-control text-muted hover:text-danger" aria-label="Удалить пункт" @click="removeItem(index)"><AppIcon name="xmark" :size="16" /></button>
        </div>
        <button type="button" :disabled="disabled" class="inline-flex min-h-9 items-center gap-1.5 px-1 text-sm text-link hover:text-content" @click="addItem"><AppIcon name="plus" :size="14" />Добавить пункт</button>
      </div>

      <!-- table -->
      <div v-else-if="modelValue.type === 'table'">
        <CardTableEditor :model-value="tableRows" :disabled="disabled" @update:model-value="tableRows = $event" />
      </div>

      <!-- image -->
      <img v-else-if="modelValue.type === 'image' && modelValue.url" :src="modelValue.url" alt="Изображение карточки" class="max-w-full rounded-control">
      <p v-else-if="modelValue.type === 'image'" class="px-1 py-1 text-sm text-muted">Изображение скоро</p>

      <!-- unknown → read-only -->
      <p v-else class="px-1 py-1 text-sm text-muted">Содержимое этого типа недоступно для редактирования</p>
    </div>

    <button
      type="button"
      :disabled="disabled"
      class="absolute -right-2 -top-2 grid h-6 w-6 place-items-center rounded-full border border-divider bg-raised text-muted opacity-0 hover:text-danger group-hover:opacity-100 focus-visible:opacity-100"
      aria-label="Удалить блок"
      @click="emit('remove')"
    >
      <AppIcon name="xmark" :size="12" />
    </button>
  </div>
</template>
