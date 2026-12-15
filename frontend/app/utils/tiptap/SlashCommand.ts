import { Extension } from '@tiptap/core'
import Suggestion from '@tiptap/suggestion'
import { VueRenderer } from '@tiptap/vue-3'
import SlashMenu from '~/components/content/SlashMenu.vue'
import { filterBlocks } from '~/utils/tiptap/blockCommands'
import type { BlockCommand } from '~/utils/tiptap/blockCommands'

// Slash-меню «/»: набор вставок блоков, как в Notion. Навигация — стрелками ↑↓, выбор Enter.

export const SlashCommand = Extension.create<{ onImage: () => void }>({
  name: 'slashCommand',
  addOptions() { return { onImage: () => {} } },

  addProseMirrorPlugins() {
    return [
      Suggestion<BlockCommand, BlockCommand>({
        editor: this.editor,
        char: '/',
        allowSpaces: false,
        // По выбору пункта: удаляем введённый «/запрос» и выполняем команду.
        command: ({ editor, range, props }) => {
          if (range) editor.chain().focus().deleteRange(range).run()
          if (props.action === 'image') this.options.onImage()
          else props.run(editor.chain().focus()).run()
        },
        items: ({ query }) => filterBlocks(query),
        render: () => {
          let component: VueRenderer | null = null
          let unmount: (() => void) | null = null
          // Актуальный список items. На onStart он пуст (items подгружаются асинхронно),
          // поэтому замыкание на onStart-props ломает выбор. Храним список в переменной,
          // обновляемой в onStart/onUpdate.
          let currentItems: BlockCommand[] = []
          return {
            onStart(props) {
              currentItems = props.items
              component = new VueRenderer(SlashMenu, {
                props: {
                  items: currentItems.map(i => ({ title: i.title, icon: i.icon })),
                  select: (index: number) => {
                    const item = currentItems[index]
                    if (item) props.command(item)
                  },
                },
                editor: props.editor,
              })
              unmount = props.mount(component.element as HTMLElement)
            },
            onUpdate(props) {
              currentItems = props.items
              component?.updateProps({ items: currentItems.map(i => ({ title: i.title, icon: i.icon })) })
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
