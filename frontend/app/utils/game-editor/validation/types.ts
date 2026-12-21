/** Ошибка валидации одного поля или блока настроек этапа. */
export interface ValidationIssue {
  /** Путь к нарушенному полю настроек. */
  path: string
  /** Человекочитаемое сообщение об ошибке. */
  message: string
}

/** Результат валидации: успех без ошибок или список нарушений. */
export type ValidationResult =
  | { valid: true }
  | { valid: false; issues: ValidationIssue[] }

/** Возвращает успешный результат валидации. */
export function validResult(): ValidationResult {
  return { valid: true }
}

/** Создаёт результат валидации со списком нарушений. */
export function invalidResult(issues: ValidationIssue[]): ValidationResult {
  return { valid: false, issues }
}

/** Создаёт описание ошибки для указанного пути поля. */
export function issue(path: string, message: string): ValidationIssue {
  return { path, message }
}
