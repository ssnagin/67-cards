export type GameStage = {
  id: string
  type: string
  title: string
  deckId?: string | null
  jeopardy?: { seconds: number; wrongPenalty: number | null; answerMode?: 'MANUAL' | 'CHOICE'; manualBonusPercent?: number; selectionMode?: 'HOST' | 'VOTE' | 'ROUND_ROBIN'; voteCloseMode?: 'ALL' | 'HOST'; categories: { id: string; title: string; deckId: string; prices: { cardId: string; points: number }[] }[] } | null
  quiz?: { seconds: number; points: number; speedBonus: number; wrongPenalty: number } | null
  market?: { question: string; outcomeA: string; outcomeB: string; seconds: number; minBet: number; maxBet: number; allowChange: boolean; showPool: boolean; noWinners: 'NONE' | 'RETURN' | 'REWARD' | 'PENALTY'; noWinnersAmount: number; noBets: 'NONE' | 'REWARD' | 'PENALTY'; noBetsAmount: number; imageId?: string | null; presetOutcome?: 0 | 1 | null; videoId?: string | null } | null
  roulette?: { seconds: number; minBet: number; maxBet: number; weights: number[]; multipliers: number[] } | null
  caseSettings?: {
    launchMode: 'AUTO' | 'HOST'
    sectors: { id: string; title: string; weight: number; kind: 'POINTS' | 'PERCENT'; amount: number | null; minPercent: number | null; maxPercent: number | null }[]
  } | null
  auction?: {
    seconds: number
    minimumStep: number
    extensionSeconds: number
    closeMode: 'TIMED' | 'HOST'
    stepType: 'LINEAR' | 'EXPONENTIAL'
    disputeMethod: 'HIGHEST_BID'
    noBidAction: 'SKIP'
    lots: { id: string; title: string; description: string; reward: string; startPrice: number; imageId?: string | null }[]
  } | null
}

export type DynamicBalance = { enabled: boolean; leaderPenalties: number[]; trailingBonuses: number[]; reductionEnabled: boolean; leadThresholdPercent: number | null; reductionFaces: number }

export type GameDraft = {
  id: string
  title: string
  updatedAt: string
  revision: number
  initialBalance: number
  dynamicBalance: DynamicBalance
  transition: { enabled: boolean; delay: number }
  stages: GameStage[]
  publishedVersionId: string | null
  publishedRevision: number | null
}

export type SaveGame = Pick<GameDraft, 'title' | 'revision' | 'stages'> & { initialBalance?: number; transition?: GameDraft['transition']; dynamicBalance?: DynamicBalance }
export type LegacyGame = Pick<GameDraft, 'id' | 'title' | 'updatedAt' | 'stages'>
