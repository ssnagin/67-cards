import type { GameStage } from '../../../types/content/game.ts'
import { invalidResult, issue, validResult, type ValidationResult } from './types.ts'

/** Текст ошибки для блока аукциона. */
export const AUCTION_ERROR = 'Проверьте время торгов, шаг, продление и начальные цены лотов.'

/** Валидирует настроек аукциона: проверяет время торгов, шаг, окно продления и стартовые цены лотов.
 * @param auction проверяемые настройки этапа
 * @returns результат валидации без исключений
 */
export function validateAuctionSettings(auction: NonNullable<GameStage['auction']>): ValidationResult {
  const secondsValid = Number.isInteger(auction.seconds) && auction.seconds >= 1 && auction.seconds <= 3600
  const stepValid = Number.isInteger(auction.minimumStep) && auction.minimumStep >= 1 && auction.minimumStep <= 1000000
  const extensionValid = Number.isInteger(auction.extensionSeconds) && auction.extensionSeconds >= 0 && auction.extensionSeconds <= 3600
  const lotsValid = auction.lots.every(lot => Number.isInteger(lot.startPrice) && lot.startPrice >= 0 && lot.startPrice <= 1000000000)
  if (!secondsValid || !stepValid || !extensionValid || !lotsValid) {
    return invalidResult([issue('auction', AUCTION_ERROR)])
  }
  return validResult()
}
