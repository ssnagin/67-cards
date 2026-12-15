export type GameStage = {
  id: string
  type: string
  title: string
  deckId?: string | null
  quiz?: { seconds: number; points: number; speedBonus: number; wrongPenalty: number } | null
  market?: { question: string; outcomeA: string; outcomeB: string; seconds: number; minBet: number; maxBet: number; allowChange: boolean; showPool: boolean; noWinners: 'NONE' | 'RETURN' | 'REWARD' | 'PENALTY'; noWinnersAmount: number; noBets: 'NONE' | 'REWARD' | 'PENALTY'; noBetsAmount: number; imageId?: string | null } | null
}

export type GameDraft = {
  id: string
  title: string
  updatedAt: string
  revision: number
  initialBalance: number
  transition: { enabled: boolean; delay: number }
  stages: GameStage[]
  publishedVersionId: string | null
  publishedRevision: number | null
}

export type SaveGame = Pick<GameDraft, 'title' | 'revision' | 'stages'> & { initialBalance?: number; transition?: GameDraft['transition'] }
export type LegacyGame = Pick<GameDraft, 'id' | 'title' | 'updatedAt' | 'stages'>
