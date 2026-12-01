export type ContentBlockType = 'text' | 'image' | 'table' | 'list'

export type ContentBlock = {
  type: ContentBlockType
  content?: string   // для text (markdown)
  fileId?: string    // для image (GridFS/S3 key)
  url?: string       // альтернатива fileId
  data?: unknown     // для table { rows }, list { items, ordered? } и прочих структур
}

export type CardSide = {
  blocks: ContentBlock[]
}

export type Card = {
  id: string
  deckId: string
  position?: number | null
  depth?: number | null
  front: CardSide
  back: CardSide
}