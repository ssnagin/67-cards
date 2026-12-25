export type StageTone = 'teal' | 'orange' | 'terracotta' | 'navy' | 'sage' | 'neutral'

export type StageMetadata = {
  label: string
  tone: StageTone
  hint: string
}

export const stageMetadata = {
  QUIZ: { label: 'Викторина', tone: 'teal', hint: 'Вопросы с вариантами ответа' },
  JEOPARDY: { label: 'Своя игра', tone: 'terracotta', hint: 'Категории, стоимости и «Готов»' },
  MARKET: { label: 'Рынок прогнозов', tone: 'orange', hint: 'Ставки на два исхода' },
  AUCTION: { label: 'Аукцион', tone: 'navy', hint: 'Лоты и повышение ставок' },
  ROULETTE: { label: 'Рулетка', tone: 'sage', hint: 'Ставки и колесо 0–36' },
  CASE: { label: 'Кейс', tone: 'terracotta', hint: 'Случайные секторы и эффекты' },
} satisfies Record<string, StageMetadata>

export function stageMeta(type: string): StageMetadata {
  return (stageMetadata as Record<string, StageMetadata>)[type] ?? {
    label: `Неизвестный тип: ${type}`,
    tone: 'neutral',
    hint: 'Этот тип этапа пока не поддерживается',
  }
}
