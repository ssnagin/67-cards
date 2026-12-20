import type { GameStage } from '../../../types/content/game.ts'
import { invalidResult, issue, validResult, type ValidationResult } from './types.ts'

export const ROULETTE_ERROR = 'Проверьте время, ставки, веса и коэффициенты рулетки.'

export function validateRouletteSettings(roulette: NonNullable<GameStage['roulette']>): ValidationResult {
  const secondsValid = Number.isInteger(roulette.seconds) && roulette.seconds >= 1 && roulette.seconds <= 3600
  const betsValid = Number.isInteger(roulette.minBet)
    && Number.isInteger(roulette.maxBet)
    && roulette.minBet >= 1
    && roulette.maxBet <= 1000000
    && roulette.maxBet >= roulette.minBet
  const weightsValid = roulette.weights.length === 37
    && roulette.weights.every(value => Number.isInteger(value) && value >= 0 && value <= 1000000)
    && roulette.weights.some(value => value > 0)
  const multipliersValid = roulette.multipliers.length === 5
    && roulette.multipliers.every(value =>
      Number.isFinite(value) && value >= 0 && value <= 1000
      && Math.abs(value * 100 - Math.round(value * 100)) <= 1e-7)
  if (!secondsValid || !betsValid || !weightsValid || !multipliersValid) {
    return invalidResult([issue('roulette', ROULETTE_ERROR)])
  }
  return validResult()
}
