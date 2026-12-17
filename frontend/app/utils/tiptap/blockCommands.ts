import type { ChainedCommands } from '@tiptap/core'
import type { IconName } from '~/components/base/AppIcon.vue'

// Единый список блоков для вставки (используется и slash-меню «/», и кнопкой «+»).
export interface BlockCommand {
  title: string
  icon: IconName
  action?: 'image'
  // Добавляет команду к цепочке и возвращает её (run() вызывается один раз в конце).
  run: (chain: ChainedCommands) => ChainedCommands
}

export const BLOCK_COMMANDS: BlockCommand[] = [
  { title: 'Текст', icon: 'paragraph', run: c => c.setParagraph() },
  { title: 'Заголовок 1', icon: 'heading', run: c => c.toggleHeading({ level: 1 }) },
  { title: 'Заголовок 2', icon: 'heading', run: c => c.toggleHeading({ level: 2 }) },
  { title: 'Заголовок 3', icon: 'heading', run: c => c.toggleHeading({ level: 3 }) },
  { title: 'Маркированный список', icon: 'list', run: c => c.toggleBulletList() },
  { title: 'Нумерованный список', icon: 'list-ordered', run: c => c.toggleOrderedList() },
  { title: 'Таблица', icon: 'table', run: c => c.insertTable({ rows: 3, cols: 3, withHeaderRow: true }) },
  { title: 'Изображение', icon: 'image', action: 'image', run: c => c },
  { title: 'Разделитель', icon: 'divider', run: c => c.setHorizontalRule() },
]

export function filterBlocks(query: string): BlockCommand[] {
  const q = query.toLowerCase()
  return BLOCK_COMMANDS.filter(item => item.title.toLowerCase().includes(q))
}
