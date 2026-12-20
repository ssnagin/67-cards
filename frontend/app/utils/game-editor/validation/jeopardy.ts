import type { GameStage } from '../../../types/content/game.ts'
import { invalidResult, issue, validResult, type ValidationResult } from './types.ts'

export const JEOPARDY_ERROR = 'Проверьте время, штраф и коэффициент ответа.'

export function validateJeopardySettings(jeopardy: NonNullable<GameStage['jeopardy']>): ValidationResult {
  const secondsValid = Number.isInteger(jeopardy.seconds) && jeopardy.seconds >= 1 && jeopardy.seconds <= 3600
  const penaltyValid = jeopardy.wrongPenalty === null
    || (Number.isInteger(jeopardy.wrongPenalty) && jeopardy.wrongPenalty >= 0 && jeopardy.wrongPenalty <= 1000000)
  const bonus = jeopardy.manualBonusPercent ?? 100
  const bonusValid = Number.isInteger(bonus) && bonus >= 100 && bonus <= 1000
  if (!secondsValid || !penaltyValid || !bonusValid) return invalidResult([issue('jeopardy', JEOPARDY_ERROR)])
  return validResult()
}
