export interface ValidationIssue {
  path: string
  message: string
}

export type ValidationResult =
  | { valid: true }
  | { valid: false; issues: ValidationIssue[] }

export function validResult(): ValidationResult {
  return { valid: true }
}

export function invalidResult(issues: ValidationIssue[]): ValidationResult {
  return { valid: false, issues }
}

export function issue(path: string, message: string): ValidationIssue {
  return { path, message }
}
