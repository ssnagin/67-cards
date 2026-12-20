import type { GameStage } from '../../../types/content/game.ts'
import { invalidResult, issue, validResult, type ValidationResult } from './types.ts'

export const AUCTION_ERROR = 'Проверьте время торгов, шаг, продление и начальные цены лотов.'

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
