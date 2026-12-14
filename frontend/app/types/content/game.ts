export type GameStage = {
  id: string
  type: string
  title: string
  deckId?: string | null
}

export type GameDraft = {
  id: string
  title: string
  updatedAt: string
  revision: number
  stages: GameStage[]
  publishedVersionId: string | null
  publishedRevision: number | null
}

export type SaveGame = Pick<GameDraft, 'title' | 'revision' | 'stages'>
export type LegacyGame = Pick<GameDraft, 'id' | 'title' | 'updatedAt' | 'stages'>
