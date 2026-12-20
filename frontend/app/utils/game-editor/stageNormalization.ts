import type { GameStage } from '../../types/content/game.ts'

export function cloneStage(stage: GameStage): GameStage {
  return JSON.parse(JSON.stringify(stage)) as GameStage
}

// maxBet скрыт из формы, но схема хранит его для совместимости; нормализуем только снимок для отправки.
export function normalizeStageForSave(stage: GameStage): GameStage {
  const snapshot = cloneStage(stage)
  if (snapshot.market) snapshot.market.maxBet = Math.max(snapshot.market.maxBet ?? 0, snapshot.market.minBet ?? 0)
  if (snapshot.roulette) snapshot.roulette.maxBet = Math.max(snapshot.roulette.maxBet ?? 0, snapshot.roulette.minBet ?? 0)
  return snapshot
}
