import type { JSONContent } from '@tiptap/core'

// Тип блока карточки. `richText` — новый «Notion-like» блок: ProseMirror JSON-документ
// (текст + списки + таблицы в одном дереве), редактируется через Tiptap.
// Старые типы (text/list/table) остаются для read-only отображения и ленивой миграции.
/** Тип блока карточки: текст, изображение, таблица, список или richText-документ Tiptap. */
export type ContentBlockType = 'text' | 'image' | 'table' | 'list' | 'richText'

/** Один блок содержимого стороны карточки; набор полей зависит от `type`. */
export type ContentBlock = {
  type: ContentBlockType
  content?: string   // для text (markdown, legacy)
  fileId?: string    // для image (GridFS/S3 key)
  url?: string       // альтернатива fileId
  data?: unknown     // для table { rows }, list { items }, richText { doc } и прочих структур
}

/** Хранилище richText-блока: полный ProseMirror-документ Tiptap. */
export type RichTextData = {
  doc: JSONContent
}

/** Одна сторона карточки (лицевая или обратная) со списком блоков. */
export type CardSide = {
  blocks: ContentBlock[]
}

/** Карточка колоды: позиция, категория, баллы, стороны и настройки квиза. */
export type Card = {
  id: string
  deckId: string
  position?: number | null
  depth?: number | null
  categoryId?: string | null
  points?: number | null
  front: CardSide
  back: CardSide
  quizOptions?: string[] | null
  correctOption?: number | null
  correctOptions?: number[] | null
  answerRule?: 'ANY' | 'ALL' | null
  imageId?: string | null
}
