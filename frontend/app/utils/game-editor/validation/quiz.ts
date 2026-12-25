import type { GameStage } from '../../../types/content/game.ts'
import { invalidResult, issue, validResult, type ValidationResult } from './types.ts'

/** Текст ошибки для блока викторины. */
export const QUIZ_ERROR = 'Проверьте время и диапазон ставок или баллов.'

/** Валидирует настроек викторины: проверяет время и диапазон баллов/штрафов.
 * @param quiz проверяемые настройки этапа
 * @returns результат валидации без исключений
 */
export function validateQuizSettings(quiz: NonNullable<GameStage['quiz']>): ValidationResult {
  const secondsValid = Number.isInteger(quiz.seconds) && quiz.seconds >= 1 && quiz.seconds <= 3600
  const fields = [quiz.points, quiz.speedBonus, quiz.wrongPenalty]
  const fieldsValid = fields.every(value => Number.isInteger(value) && value >= 0 && value <= 1000000)
  if (!secondsValid || !fieldsValid) return invalidResult([issue('quiz', QUIZ_ERROR)])
  return validResult()
}
