import type { ContentBlock, ContentBlockType } from '~/types/content/card'

// Фабрика нового блока по типу. Единственное место, где задаётся дефолтная структура
// list/table/text — редакторы и вставка «+» используют её, чтобы не дублировать схему.
export function makeBlock(type: ContentBlockType): ContentBlock {
  if (type === 'list') return { type, data: { items: [''] } }
  if (type === 'table') return { type, data: { rows: [['', ''], ['', '']] } }
  if (type === 'image') return { type }
  return { type, content: '' }
}

// Типы, которые пользователь может вставить через меню «+» (image — позже, через S3).
export const INSERTABLE_BLOCK_TYPES: { type: ContentBlockType; label: string; icon: 'text' | 'list' | 'table' }[] = [
  { type: 'text', label: 'Текст', icon: 'text' },
  { type: 'list', label: 'Список', icon: 'list' },
  { type: 'table', label: 'Таблица', icon: 'table' },
]
