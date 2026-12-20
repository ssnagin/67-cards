<script setup lang="ts">
import { EditorContent, useEditor } from '@tiptap/vue-3'
import { BubbleMenu } from '@tiptap/vue-3/menus'
import StarterKit from '@tiptap/starter-kit'
import { TableKit } from '@tiptap/extension-table/kit'
import Placeholder from '@tiptap/extension-placeholder'
import AppIcon from '~/components/base/AppIcon.vue'
import { emptyDoc } from '~/utils/content/richText'
import { SlashCommand } from '~/utils/tiptap/SlashCommand'
import { BLOCK_COMMANDS } from '~/utils/tiptap/blockCommands'
import type { BlockCommand } from '~/utils/tiptap/blockCommands'
import type { JSONContent } from '@tiptap/core'

// Один Tiptap-редактор на КАРТОЧКУ: вопрос и ответ в одном документе, разделённые
// узлом answerDivider. Хранит и эмитит ProseMirror JSON (v-model на JSONContent).
const props = defineProps<{
  modelValue: JSONContent
  editable?: boolean
  placeholder?: string
}>()
const emit = defineEmits<{ 'update:modelValue': [doc: JSONContent]; image: [] }>()

// Содержимое редактора — всегда валидный ProseMirror-документ. Родитель (CardEditor)
// гарантирует это через cardToDoc/ensureValidDoc, но на всякий случай не передаём
// `content` как undefined/пустой объект: иначе Tiptap создаст пустой документ без
// inline-узлов, и курсор нельзя будет поставить (ошибка «TextSelection endpoint not
// pointing into a node with inline content (doc)»).
function initialContent(): JSONContent {
  const doc = props.modelValue
  return doc && typeof doc === 'object' && doc.type === 'doc' ? doc : emptyDoc()
}

const editor = useEditor({
  content: initialContent(),
  editable: true,
  autofocus: false,
  extensions: [
    StarterKit.configure({
      heading: { levels: [1, 2, 3] },
      link: { openOnClick: false, autolink: true },
    }),
    TableKit.configure({ table: { resizable: true } }),
    Placeholder.configure({ placeholder: props.placeholder ?? 'Введите текст…' }),
    SlashCommand.configure({ onImage: () => emit('image') }),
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
// `deep: true` + `immediate: true` нужны, чтобы: (1) подхватить контент, если редактор
// создался раньше, чем вычислился modelValue; (2) отследить вложенные изменения doc,
// а не только смену ссылки на корневой объект.
watch(
  () => props.modelValue,
  (doc) => {
    const current = editor.value
    if (!current) return
    const next = doc && typeof doc === 'object' && doc.type === 'doc' ? doc : emptyDoc()
    if (JSON.stringify(current.getJSON()) !== JSON.stringify(next)) {
      current.commands.setContent(next, { emitUpdate: false })
    }
  },
  { immediate: true, deep: true },
)

onBeforeUnmount(() => editor.value?.destroy())

// Автофокус + гарантия editable при монтировании активной карточки.
// `useEditor` создаёт Editor в onMounted, поэтому setEditable/focus — после nextTick.
onMounted(() => {
  nextTick(() => {
    editor.value?.setEditable(true)
    editor.value?.commands.focus('start')
  })
})

defineExpose({ focus: () => editor.value?.commands.focus() })

// Кнопка «+» слева: открывает меню вставки блока (тот же список, что и slash-меню).
const plusOpen = ref(false)
function insertBlock(block: BlockCommand) {
  const current = editor.value
  if (!current) return
  plusOpen.value = false
  if (block.action === 'image') { emit('image'); return }
  block.run(current.chain().focus()).run()
}

// Ручное позиционирование кнопки «+»: ставим её слева от БЛОКА (строки) с курсором,
// а не у самого курсора. FloatingMenu всегда использует posToDOMRect(selection), поэтому
// считаем top сами через coordsAtPos от начала текущего блока.
const rootEl = ref<HTMLElement | null>(null)
const plusTop = ref(0)
const inTable = ref(false)

function updatePlusPosition() {
  const ed = editor.value
  const root = rootEl.value
  if (!ed || !root) return
  inTable.value = ed.isActive('table')
  try {
    const { from } = ed.state.selection
    const coords = ed.view.coordsAtPos(from)
    const rootRect = root.getBoundingClientRect()
    plusTop.value = coords.top - rootRect.top
  } catch {
    /* noop */
  }
}

function onEditorTransaction() {
  nextTick(updatePlusPosition)
}

watch(
  editor,
  (ed) => {
    if (!ed) return
    ed.on('selectionUpdate', updatePlusPosition)
    ed.on('transaction', onEditorTransaction)
  },
  { immediate: true },
)

// Закрытие меню «+» по клику вне.
function onPlusDocClick(event: MouseEvent) {
  const el = event.target as Node
  if (!(el instanceof Element) || !el.closest('[data-plus-menu]')) plusOpen.value = false
}
onMounted(() => document.addEventListener('click', onPlusDocClick))
onBeforeUnmount(() => document.removeEventListener('click', onPlusDocClick))

</script>

<template>
  <div ref="rootEl" class="rich-editor">
    <!-- ClientOnly + v-if: гарантия, что Tiptap монтируется только на клиенте и после
         инициализации editor (иначе при SSR/гидратации EditorContent рендерит пустоту,
         и курсор некуда ставить). -->
    <ClientOnly>
      <EditorContent v-if="editor" :editor="editor" />
      <div v-else class="py-1 text-sm text-muted">Загрузка редактора…</div>
    </ClientOnly>

    <!-- Кнопка «+» слева от текущей строки (gutter): открывает меню вставки блока. -->
    <div
      v-if="editor"
      data-plus-menu
      class="plus-anchor"
      :style="{ top: `${plusTop}px` }"
    >
      <button
        type="button"
        class="group grid h-11 w-11 place-items-center rounded-full text-muted hover:text-content focus-visible:outline focus-visible:outline-2 focus-visible:outline-focus"
        :aria-expanded="plusOpen"
        aria-label="Добавить блок"
        title="Добавить блок"
        @mousedown.prevent
        @click="plusOpen = !plusOpen"
      >
        <span class="pointer-events-none grid h-6 w-6 place-items-center rounded-full border border-divider bg-raised transition-colors group-hover:bg-surface">
          <AppIcon :name="plusOpen ? 'xmark' : 'plus'" :size="14" />
        </span>
      </button>

      <div v-if="plusOpen" class="absolute left-0 top-full w-56 overflow-hidden rounded-control border border-divider bg-raised py-1 shadow-lg">
        <button
          v-for="block in BLOCK_COMMANDS"
          :key="block.title"
          type="button"
          class="flex w-full items-center gap-2.5 px-3 py-2 text-left text-[14px] text-content hover:bg-surface focus-visible:outline focus-visible:outline-2 focus-visible:outline-focus"
          @mousedown.prevent
          @click="insertBlock(block)"
        >
          <AppIcon :name="block.icon" :size="15" class="text-muted" />
          {{ block.title }}
        </button>
      </div>
    </div>

    <div v-if="editor && inTable" class="my-2 flex flex-wrap gap-2" role="toolbar" aria-label="Действия с таблицей">
      <button type="button" class="min-h-11 px-2 text-sm text-link underline" @mousedown.prevent @click="editor.chain().focus().addRowAfter().run()">Добавить строку</button>
      <button type="button" class="min-h-11 px-2 text-sm text-link underline" @mousedown.prevent @click="editor.chain().focus().deleteRow().run()">Удалить строку</button>
      <button type="button" class="min-h-11 px-2 text-sm text-link underline" @mousedown.prevent @click="editor.chain().focus().addColumnAfter().run()">Добавить столбец</button>
      <button type="button" class="min-h-11 px-2 text-sm text-link underline" @mousedown.prevent @click="editor.chain().focus().deleteColumn().run()">Удалить столбец</button>
      <button type="button" class="min-h-11 px-2 text-sm text-danger underline" @mousedown.prevent @click="editor.chain().focus().deleteTable().run()">Удалить таблицу</button>
    </div>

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

/* Кнопка «+» в левом gutter — позиционируется по top из скрипта, левее текста. */
.plus-anchor {
  position: absolute;
  right: 100%;
  z-index: 40;
  transform: translateY(-10px);
}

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
