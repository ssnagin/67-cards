import type { DynamicBalance } from '../../types/content/game.ts'
import { invalidResult, issue, validResult, type ValidationResult } from './validation/types.ts'

export const GENERAL_NUMBERS_ERROR = 'Проверьте баланс и задержку от 3 до 120 секунд.'
export const DYNAMIC_BALANCE_ERROR = 'Проверьте проценты, порог отрыва и число граней.'

export function validateGeneralNumbers(initialBalance: number, transitionDelay: number): ValidationResult {
  const balanceValid = Number.isInteger(initialBalance) && initialBalance >= 0 && initialBalance <= 1000000
  const delayValid = Number.isInteger(transitionDelay) && transitionDelay >= 3 && transitionDelay <= 120
  if (!balanceValid || !delayValid) return invalidResult([issue('initialBalance', GENERAL_NUMBERS_ERROR)])
  return validResult()
}

export function validateDynamicBalance(balance: DynamicBalance): ValidationResult {
  const percentagesValid = [...balance.leaderPenalties, ...balance.trailingBonuses]
    .every(value => Number.isInteger(value) && value >= 0 && value <= 100)
  const leadThresholdValid = !balance.reductionEnabled
    || (balance.leadThresholdPercent !== null
      && Number.isInteger(balance.leadThresholdPercent)
      && balance.leadThresholdPercent >= 0
      && balance.leadThresholdPercent <= 1000000000)
  const facesValid = Number.isInteger(balance.reductionFaces) && balance.reductionFaces >= 1 && balance.reductionFaces <= 6
  if (!percentagesValid || !leadThresholdValid || !facesValid) return invalidResult([issue('dynamicBalance', DYNAMIC_BALANCE_ERROR)])
  return validResult()
}
