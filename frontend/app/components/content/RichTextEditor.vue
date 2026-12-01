<script setup lang="ts">
import { EditorContent, useEditor } from '@tiptap/vue-3'
import { BubbleMenu } from '@tiptap/vue-3/menus'
import StarterKit from '@tiptap/starter-kit'
import { TableKit } from '@tiptap/extension-table/kit'
import Placeholder from '@tiptap/extension-placeholder'
import AppIcon from '~/components/base/AppIcon.vue'
import type { JSONContent } from '@tiptap/core'

// Один Tiptap-редактор на КАРТОЧКУ: вопрос и ответ в одном документе, разделённые
// узлом answerDivider. Хранит и эмитит ProseMirror JSON (v-model на JSONContent).
const props = defineProps<{
  modelValue: JSONContent
  editable?: boolean
  placeholder?: string
}>()
const emit = defineEmits<{ 'update:modelValue': [doc: JSONContent] }>()

const editor = useEditor({
  content: props.modelValue,
  editable: props.editable ?? true,
  extensions: [
    StarterKit.configure({
      heading: { levels: [1, 2, 3] },
      link: { openOnClick: false, autolink: true },
    }),
    TableKit.configure({ table: { resizable: true } }),
    Placeholder.configure({ placeholder: props.placeholder ?? 'Введите текст…' }),
  ],
  editorProps: {
    attributes: {
      class: 'tiptap',
    },
  },
  onUpdate({ editor: current }) {
    emit('update:modelValue', current.getJSON() as JSONContent)
  },
})

// Синхронизация извне (после сохранения/миграции родитель пересоздаёт doc).
watch(
  () => props.modelValue,
  (doc) => {
    const current = editor.value
    if (!current) return
    if (JSON.stringify(current.getJSON()) !== JSON.stringify(doc)) {
      current.commands.setContent(doc, { emitUpdate: false })
    }
  },
)

watch(
  () => props.editable,
  (value) => editor.value?.setEditable(value ?? true),
)

onBeforeUnmount(() => editor.value?.destroy())

// Автофокус при монтировании активной карточки — сразу можно печатать.
onMounted(() => {
  nextTick(() => editor.value?.commands.focus('start'))
})

defineExpose({ focus: () => editor.value?.commands.focus() })
</script>

<template>
  <div class="rich-editor">
    <EditorContent :editor="editor" />

    <BubbleMenu
      v-if="editor"
      :editor="editor"
      :options="{ placement: 'top' }"
      class="flex items-center gap-0.5 rounded-control border border-divider bg-raised p-1 shadow-lg"
    >
      <button type="button" class="bubble-btn" :class="{ 'is-active': editor.isActive('bold') }" aria-label="Жирный" @click="editor.chain().focus().toggleBold().run()"><AppIcon name="bold" :size="15" /></button>
      <button type="button" class="bubble-btn" :class="{ 'is-active': editor.isActive('italic') }" aria-label="Курсив" @click="editor.chain().focus().toggleItalic().run()"><AppIcon name="italic" :size="15" /></button>
      <button type="button" class="bubble-btn" :class="{ 'is-active': editor.isActive('strike') }" aria-label="Зачёркнутый" @click="editor.chain().focus().toggleStrike().run()"><AppIcon name="strike" :size="15" /></button>
      <button type="button" class="bubble-btn" :class="{ 'is-active': editor.isActive('heading', { level: 1 }) }" aria-label="Заголовок" @click="editor.chain().focus().toggleHeading({ level: 1 }).run()"><AppIcon name="heading" :size="15" /></button>
    </BubbleMenu>
  </div>
</template>

<style scoped>
.rich-editor { position: relative; }

:deep(.tiptap) {
  outline: none;
  min-height: 2.5rem;
  line-height: 1.6;
  color: var(--color-text);
}

/* Placeholder */
:deep(.tiptap p.is-editor-empty:first-child::before) {
  content: attr(data-placeholder);
  color: var(--color-muted);
  pointer-events: none;
  float: left;
  height: 0;
}

/* Абзацы и заголовки */
:deep(.tiptap p) { margin: 0 0 0.25rem; }
:deep(.tiptap h1) { font-size: 1.5rem; font-weight: 700; margin: 0.5rem 0 0.25rem; }
:deep(.tiptap h2) { font-size: 1.25rem; font-weight: 700; margin: 0.5rem 0 0.25rem; }
:deep(.tiptap h3) { font-size: 1.125rem; font-weight: 600; margin: 0.5rem 0 0.25rem; }

/* Списки */
:deep(.tiptap ul), :deep(.tiptap ol) { padding-left: 1.5rem; margin: 0 0 0.25rem; }
:deep(.tiptap ul) { list-style: disc; }
:deep(.tiptap ol) { list-style: decimal; }
:deep(.tiptap li > p) { margin: 0; }

/* Ссылки */
:deep(.tiptap a) { color: var(--color-link); text-decoration: underline; cursor: pointer; }

/* Таблицы */
:deep(.tiptap table) { border-collapse: collapse; margin: 0.5rem 0; width: 100%; }
:deep(.tiptap th), :deep(.tiptap td) { border: 1px solid var(--color-divider); padding: 0.375rem 0.75rem; vertical-align: top; min-width: 2rem; text-align: left; }
:deep(.tiptap th) { background: var(--color-surface); font-weight: 600; }
:deep(.tiptap .tableWrapper) { overflow-x: auto; }
:deep(.tiptap .selectedCell) { background: var(--color-raised); }

/* Разделитель вопрос/ответ — просто линия (horizontalRule). */
:deep(.tiptap hr) {
  border: none;
  border-top: 1px solid var(--color-divider);
  margin: 0.75rem 0;
}

/* Кнопки bubble-меню */
.bubble-btn {
  display: grid;
  place-items: center;
  width: 2rem;
  height: 2rem;
  border-radius: var(--radius-control);
  color: var(--color-muted);
}
.bubble-btn:hover { background: var(--color-surface); color: var(--color-text); }
.bubble-btn.is-active { color: var(--color-focus); background: var(--color-surface); }
</style>
