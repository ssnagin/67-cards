import type { GameStage } from '../../../types/content/game.ts'
import { invalidResult, issue, validResult, type ValidationResult } from './types.ts'

/** Текст ошибки для блока рынка. */
export const MARKET_ERROR = 'Проверьте время и диапазон ставок или баллов.'

/** Валидирует настроек рынка: проверяет время, диапазон ставок и суммы политик.
 * @param market проверяемые настройки этапа
 * @returns результат валидации без исключений
 */
export function validateMarketSettings(market: NonNullable<GameStage['market']>): ValidationResult {
  const secondsValid = Number.isInteger(market.seconds) && market.seconds >= 1 && market.seconds <= 3600
  const numbers = [market.minBet, market.maxBet, market.noWinnersAmount, market.noBetsAmount]
  const numbersValid = numbers.every(value => Number.isInteger(value) && value >= 0 && value <= 1000000)
  if (!secondsValid || !numbersValid || market.minBet > market.maxBet) {
    return invalidResult([issue('market', MARKET_ERROR)])
  }
  return validResult()
}
