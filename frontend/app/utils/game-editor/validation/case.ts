import type { GameStage } from '../../../types/content/game.ts'
import { invalidResult, issue, validResult, type ValidationResult } from './types.ts'

/** Текст ошибки для блока кейса. */
export const CASE_ERROR = 'Проверьте режим запуска, названия, веса и эффекты секторов кейса.'

/** Валидирует настроек кейса: проверяет режим запуска, число и названия секторов, веса и параметры эффектов.
 * @param caseSettings проверяемые настройки этапа
 * @returns результат валидации без исключений
 */
export function validateCaseSettings(caseSettings: NonNullable<GameStage['caseSettings']>): ValidationResult {
  const launchValid = caseSettings.launchMode === 'AUTO' || caseSettings.launchMode === 'HOST'
  const countValid = caseSettings.sectors.length >= 1 && caseSettings.sectors.length <= 50
  const sectorsValid = caseSettings.sectors.every(sector => {
    const titleValid = typeof sector.title === 'string' && !!sector.title.trim() && sector.title.length <= 200
    const weightValid = Number.isInteger(sector.weight) && sector.weight >= 0 && sector.weight <= 1000000
    const effectValid = sector.kind === 'POINTS'
      ? Number.isInteger(sector.amount) && sector.amount! >= -1000000000 && sector.amount! <= 1000000000
      : sector.kind === 'PERCENT'
        ? Number.isInteger(sector.minPercent) && Number.isInteger(sector.maxPercent)
          && sector.minPercent! >= -100 && sector.maxPercent! <= 1000 && sector.minPercent! <= sector.maxPercent!
        : false
    return titleValid && weightValid && effectValid
  })
  const positiveWeight = caseSettings.sectors.some(sector => sector.weight > 0)
  if (!launchValid || !countValid || !sectorsValid || !positiveWeight) {
    return invalidResult([issue('caseSettings', CASE_ERROR)])
  }
  return validResult()
}
