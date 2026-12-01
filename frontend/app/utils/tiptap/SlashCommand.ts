import { Extension } from '@tiptap/core'
import type { ChainedCommands } from '@tiptap/core'
import Suggestion from '@tiptap/suggestion'
import { VueRenderer } from '@tiptap/vue-3'
import type { IconName } from '~/components/base/AppIcon.vue'
import SlashMenu from '~/components/content/SlashMenu.vue'

// Slash-меню «/»: набор вставок блоков, как в Notion.

interface CommandItem {
  title: string
  icon: IconName
  command: (chain: ChainedCommands) => void
}

function commandItems(): CommandItem[] {
  return [
    { title: 'Текст', icon: 'paragraph', command: c => c.setParagraph().run() },
    { title: 'Заголовок 1', icon: 'heading', command: c => c.toggleHeading({ level: 1 }).run() },
    { title: 'Заголовок 2', icon: 'heading', command: c => c.toggleHeading({ level: 2 }).run() },
    { title: 'Заголовок 3', icon: 'heading', command: c => c.toggleHeading({ level: 3 }).run() },
    { title: 'Маркированный список', icon: 'list', command: c => c.toggleBulletList().run() },
    { title: 'Нумерованный список', icon: 'list-ordered', command: c => c.toggleOrderedList().run() },
    { title: 'Таблица', icon: 'table', command: c => c.insertTable({ rows: 3, cols: 3, withHeaderRow: true }).run() },
    { title: 'Разделитель', icon: 'divider', command: c => c.setHorizontalRule().run() },
    { title: 'Разделитель «Ответ»', icon: 'divider', command: c => c.setAnswerDivider().run() },
  ]
}

export const SlashCommand = Extension.create({
  name: 'slashCommand',

  addProseMirrorPlugins() {
    return [
      Suggestion<CommandItem, CommandItem>({
        editor: this.editor,
        char: '/',
        allowSpaces: false,
        // По выбору пункта: удаляем введённый «/» и выполняем команду.
        command: ({ editor, range, props }) => {
          props.command(editor.chain().focus().deleteRange(range))
        },
        items: ({ query }) =>
          commandItems().filter(item => item.title.toLowerCase().includes(query.toLowerCase())),
        render: () => {
          let component: VueRenderer | null = null
          let unmount: (() => void) | null = null
          return {
            onStart(props) {
              component = new VueRenderer(SlashMenu, {
                props: {
                  items: props.items.map(i => ({ title: i.title, icon: i.icon })),
                  activeIndex: 0,
                  select: (index: number) => {
                    const item = props.items[index]
                    if (item) props.command(item)
                  },
                },
                editor: props.editor,
              })
              unmount = props.mount(component.element as HTMLElement)
            },
            onUpdate(props) {
              component?.updateProps({ items: props.items.map(i => ({ title: i.title, icon: i.icon })) })
            },
            onKeyDown(props) {
              if (props.event.key === 'Escape') {
                unmount?.()
                return true
              }
              return false
            },
            onExit() {
              unmount?.()
              component?.destroy()
              component = null
            },
          }
        },
      }),
    ]
  },
})
