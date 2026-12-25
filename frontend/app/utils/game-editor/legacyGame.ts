import type { LegacyGame } from '../../types/content/game'

export const LEGACY_INVALID_FORMAT = 'Перенос заблокирован: данные черновика имеют неверный формат. Данные сохранены в браузере.'
export const LEGACY_UNSUPPORTED_STAGE = 'Перенос заблокирован: в черновике есть нестандартный этап.'
export const LEGACY_EXTRA_FIELDS = 'Перенос заблокирован: в черновике есть дополнительные данные, которые сервер пока не поддерживает.'

const LEGACY_FIELDS = new Set(['id', 'title', 'updatedAt', 'stages'])
const LEGACY_STAGE_FIELDS = new Set(['id', 'type', 'title', 'deckId'])

export type LegacyStage = LegacyGame['stages'][number]

export function validStages(value: unknown): value is LegacyStage[] {
  return Array.isArray(value) && value.every(stage =>
    stage && typeof stage === 'object'
    && typeof stage.id === 'string'
    && typeof stage.type === 'string'
    && typeof stage.title === 'string'
    && (stage.deckId == null || typeof stage.deckId === 'string'))
}

export function validLegacyLocal(value: LegacyGame | undefined): boolean {
  return !value || (typeof value.title === 'string' && validStages(value.stages))
}

// Возвращает код причины, по которой перенос запрещён; null означает, что можно продолжать.
export function legacyTransferBlock(source: LegacyGame): 'format' | 'stage' | 'extra' | null {
  if (!validLegacyLocal(source)) return 'format'
  if (source.stages.some(stage => stage.type !== 'QUIZ' && stage.type !== 'Викторина')) return 'stage'
  const extraFields = Object.keys(source).some(field => !LEGACY_FIELDS.has(field))
    || source.stages.some(stage => Object.keys(stage).some(field => !LEGACY_STAGE_FIELDS.has(field)))
  return extraFields ? 'extra' : null
}

export function legacyTransferPayload(source: LegacyGame): {
  snapshot: LegacyGame
  stages: Array<{ id: string; type: string; title: string; deckId: string | null }>
} {
  const snapshot = JSON.parse(JSON.stringify(source)) as LegacyGame
  const stages = snapshot.stages.map(stage => ({
    id: stage.id,
    type: stage.type === 'Викторина' ? 'QUIZ' : stage.type,
    title: stage.title,
    deckId: stage.deckId ?? null,
  }))
  return { snapshot, stages }
}
