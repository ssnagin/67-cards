import { Extension } from '@tiptap/core'
import Suggestion from '@tiptap/suggestion'
import { VueRenderer } from '@tiptap/vue-3'
import SlashMenu from '~/components/content/SlashMenu.vue'
import { filterBlocks } from '~/utils/tiptap/blockCommands'
import type { BlockCommand } from '~/utils/tiptap/blockCommands'

// Slash-меню «/»: набор вставок блоков, как в Notion. Навигация — стрелками ↑↓, выбор Enter.

export const SlashCommand = Extension.create({
  name: 'slashCommand',

  addProseMirrorPlugins() {
    return [
      Suggestion<BlockCommand, BlockCommand>({
        editor: this.editor,
        char: '/',
        allowSpaces: false,
        // По выбору пункта: удаляем введённый «/запрос» и выполняем команду.
        // Разделяем на два шага (deleteRange затем insert), чтобы невалидный range
        // не прерывал вставку блока целиком.
        command: ({ editor, range, props }) => {
          if (range) editor.chain().focus().deleteRange(range).run()
          props.run(editor.chain().focus()).run()
        },
        items: ({ query }) => filterBlocks(query),
        render: () => {
          let component: VueRenderer | null = null
          let unmount: (() => void) | null = null
          return {
            onStart(props) {
              component = new VueRenderer(SlashMenu, {
                props: {
                  items: props.items.map(i => ({ title: i.title, icon: i.icon })),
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
              const menu = component?.ref as { move?: (d: number) => void; chooseCurrent?: () => void } | null
              if (props.event.key === 'ArrowDown') {
                menu?.move?.(1)
                return true
              }
              if (props.event.key === 'ArrowUp') {
                menu?.move?.(-1)
                return true
              }
              if (props.event.key === 'Enter') {
                menu?.chooseCurrent?.()
                return true
              }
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
