import type { GameStage } from '../../../types/content/game.ts'
import { validateQuizSettings } from './quiz.ts'
import { validateJeopardySettings } from './jeopardy.ts'
import { validateMarketSettings } from './market.ts'
import { validateRouletteSettings } from './roulette.ts'
import { validateCaseSettings } from './case.ts'
import { validateAuctionSettings } from './auction.ts'
import type { ValidationIssue, ValidationResult } from './types.ts'

export type { ValidationIssue, ValidationResult } from './types.ts'
export { validateQuizSettings, QUIZ_ERROR } from './quiz.ts'
export { validateJeopardySettings, JEOPARDY_ERROR } from './jeopardy.ts'
export { validateMarketSettings, MARKET_ERROR } from './market.ts'
export { validateRouletteSettings, ROULETTE_ERROR } from './roulette.ts'
export { validateCaseSettings, CASE_ERROR } from './case.ts'
export { validateAuctionSettings, AUCTION_ERROR } from './auction.ts'

// Порядок проверок сохраняет прежний приоритет сообщений в форме этапа.
export function validateStageSettings(stage: GameStage): ValidationIssue[] {
  const results: ValidationResult[] = []
  if (stage.roulette) results.push(validateRouletteSettings(stage.roulette))
  if (stage.caseSettings) results.push(validateCaseSettings(stage.caseSettings))
  if (stage.auction) results.push(validateAuctionSettings(stage.auction))
  if (stage.jeopardy) results.push(validateJeopardySettings(stage.jeopardy))
  if (stage.quiz) results.push(validateQuizSettings(stage.quiz))
  if (stage.market) results.push(validateMarketSettings(stage.market))
  return results.flatMap(result => result.valid ? [] : result.issues)
}
