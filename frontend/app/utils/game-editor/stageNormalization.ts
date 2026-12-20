import type { GameDraft, GameStage } from '../../types/content/game.ts'

export type GameSavePayload = Pick<GameDraft, 'title' | 'stages' | 'initialBalance' | 'transition' | 'dynamicBalance'>

export function mergeSavePayload(base: GameDraft, patch: Partial<GameSavePayload>): GameSavePayload {
  return {
    title: patch.title ?? base.title,
    stages: patch.stages ?? base.stages,
    initialBalance: patch.initialBalance ?? base.initialBalance,
    transition: patch.transition ?? base.transition,
    dynamicBalance: patch.dynamicBalance ?? base.dynamicBalance,
  }
}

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

// Каноническое глубокое сравнение без зависимости от порядка ключей и без JSON.stringify-петель.
export function deepEqualJson(a: unknown, b: unknown): boolean {
  if (Object.is(a, b)) return true
  if (a === null || b === null || typeof a !== 'object' || typeof b !== 'object') return false
  if (Array.isArray(a) || Array.isArray(b)) {
    if (!Array.isArray(a) || !Array.isArray(b) || a.length !== b.length) return false
    return a.every((value, index) => deepEqualJson(value, b[index]))
  }
  const left = a as Record<string, unknown>
  const right = b as Record<string, unknown>
  const leftKeys = Object.keys(left).filter(key => left[key] !== undefined)
  const rightKeys = Object.keys(right).filter(key => right[key] !== undefined)
  if (leftKeys.length !== rightKeys.length) return false
  return leftKeys.every(key => Object.prototype.hasOwnProperty.call(right, key) && deepEqualJson(left[key], right[key]))
}
