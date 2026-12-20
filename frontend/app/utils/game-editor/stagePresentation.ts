import type { GameStage } from '../../types/content/game'
import { stageMeta } from './stageMetadata.ts'

export type StageCollectionInfo = { title: string }
export type StageDeckStatus = 'checking' | 'available' | 'unavailable' | 'unknown'
export type StageDeckStatuses = Readonly<Record<string, StageDeckStatus | undefined>>

export function stageDisplayTitle(stage: GameStage, collectionsById: ReadonlyMap<string, StageCollectionInfo>): string {
  if (stage.type === 'MARKET') return stage.market?.question?.trim() || stage.title || 'Рынок прогнозов'
  return collectionsById.get(stage.deckId ?? '')?.title ?? stage.title
}

export function stageTypeCaption(stage: GameStage, collectionsById: ReadonlyMap<string, StageCollectionInfo>): string {
  const label = stageMeta(stage.type).label
  return stageDisplayTitle(stage, collectionsById).trim().toLowerCase() === label.toLowerCase() ? '' : label
}

export function stageSubtitle(stage: GameStage, collectionsById: ReadonlyMap<string, StageCollectionInfo>): string {
  if (stage.type === 'QUIZ' || stage.type === 'JEOPARDY') {
    if (!stage.deckId) return 'Коллекция не выбрана'
    if (collectionsById.has(stage.deckId)) return 'Коллекция: ' + collectionsById.get(stage.deckId)!.title
    return 'Коллекция: ' + stage.title
  }
  return stageMeta(stage.type).hint
}

export function stageDeckWarning(
  stage: GameStage,
  collectionsById: ReadonlyMap<string, StageCollectionInfo>,
  deckStatuses: StageDeckStatuses,
): string {
  if ((stage.type !== 'QUIZ' && stage.type !== 'JEOPARDY') || !stage.deckId) return ''
  if (collectionsById.has(stage.deckId)) return ''
  const status = deckStatuses[stage.deckId]
  if (status === 'unavailable') return 'Коллекция недоступна. Выберите другую или уберите этап.'
  if (status === 'unknown') return 'Не удалось проверить доступ к коллекции.'
  return 'Коллекции нет в списке ваших коллекций или доступ не проверен.'
}
