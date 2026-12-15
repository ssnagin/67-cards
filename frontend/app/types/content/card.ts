import type { JSONContent } from '@tiptap/core'

// Тип блока карточки. `richText` — новый «Notion-like» блок: ProseMirror JSON-документ
// (текст + списки + таблицы в одном дереве), редактируется через Tiptap.
// Старые типы (text/list/table) остаются для read-only отображения и ленивой миграции.
export type ContentBlockType = 'text' | 'image' | 'table' | 'list' | 'richText'

export type ContentBlock = {
  type: ContentBlockType
  content?: string   // для text (markdown, legacy)
  fileId?: string    // для image (GridFS/S3 key)
  url?: string       // альтернатива fileId
  data?: unknown     // для table { rows }, list { items }, richText { doc } и прочих структур
}

// Хранилище richText-блока: полный ProseMirror-документ Tiptap.
export type RichTextData = {
  doc: JSONContent
}

export type CardSide = {
  blocks: ContentBlock[]
}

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
